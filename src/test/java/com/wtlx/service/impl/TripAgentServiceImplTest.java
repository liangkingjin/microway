package com.wtlx.service.impl;

import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.streaming.OutputType;
import com.alibaba.cloud.ai.graph.streaming.StreamingOutput;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wtlx.domain.vo.TripCardVO;
import jakarta.servlet.AsyncEvent;
import org.springframework.mock.web.MockAsyncContext;
import com.wtlx.infrastructure.cancel.GenerationCancelService;
import com.wtlx.infrastructure.cancel.GenerationCancelledException;
import com.wtlx.infrastructure.cancel.GenerationRegistry;
import com.wtlx.infrastructure.memory.extraction.MemoryExtractionService;
import com.wtlx.infrastructure.rag.generation.CardSink;
import com.wtlx.service.ConversationMemoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import reactor.core.publisher.Sinks;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@ExtendWith(MockitoExtension.class)
class TripAgentServiceImplTest {
    @Mock ReactAgent agent;
    @Mock ConversationMemoryService memory;
    @Mock MemoryExtractionService extraction;
    @Mock GenerationCancelService cancelService;
    @Spy GenerationRegistry registry = new GenerationRegistry();
    @Spy ObjectMapper mapper = new ObjectMapper();
    @InjectMocks TripAgentServiceImpl service;
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ChatController())
            .setMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8))
            .build();

    @RestController
    class ChatController {
        @GetMapping("/chat")
        public SseEmitter chat() {
            return service.chatStream("问题", "thread", "request", 1L);
        }
    }

    @AfterEach
    void close() {
        service.shutdownHeartbeatExecutor();
    }

    @Test
    void streamsDeltasAndMergesReasoningInFinalAnswer() throws Exception {
        String events = finish(start(Flux.just(chunk("<thinking>第一"), chunk("第二</thinking>正文"))));
        assertTrue(events.contains("event:thinking"), events);
        assertTrue(events.contains("event:delta\ndata:正文"), events);
        assertTrue(events.contains("event:done"), events);
        assertTrue(events.contains("\"text\":\"第一第二\""), events);
        verify(memory).appendAssistantMessage("react_agent_thread", "正文", null);
        verify(extraction).extractAsync(1L, "react_agent_thread");
    }

    @Test
    void cardsReachBrowserAndHistory() throws Exception {
        TripCardVO card = TripCardVO.builder().sourceType("GUIDE").sourceId(7L).build();
        NodeOutput text = chunk("正文");
        when(agent.stream(eq("问题"), any(RunnableConfig.class))).thenAnswer(call -> {
            RunnableConfig config = call.getArgument(1);
            CardSink cards = (CardSink) config.metadata(CardSink.METADATA_KEY).orElseThrow();
            cards.publish(List.of(card));
            return Flux.just(text);
        });
        String events = finish(mvc.perform(get("/chat")).andReturn());
        assertTrue(events.contains("event:cards"), events);
        assertTrue(events.substring(events.indexOf("event:done")).contains("\"sourceId\":7"), events);
        verify(memory).appendAssistantMessage(eq("react_agent_thread"), eq("正文"), contains("\"sourceId\":7"));
    }

    @Test
    void disconnectedBrowserDoesNotCancelGeneration() throws Exception {
        Sinks.Many<NodeOutput> stream = Sinks.many().unicast().onBackpressureBuffer();
        MvcResult result = start(stream.asFlux());
        MockAsyncContext context = (MockAsyncContext) result.getRequest().getAsyncContext();
        for (var listener : context.getListeners()) {
            listener.onComplete(new AsyncEvent(context));
        }
        stream.tryEmitNext(chunk("断开后的正文"));
        stream.tryEmitComplete();
        verify(memory, timeout(3000)).appendAssistantMessage("react_agent_thread", "断开后的正文", null);
    }

    @Test
    void stopCancelsIdleSubscriptionAndSavesPartialReply() throws Exception {
        CountDownLatch subscribed = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        Flux<NodeOutput> idle = Flux.<NodeOutput>never()
                .doOnSubscribe(s -> subscribed.countDown())
                .doOnCancel(cancelled::countDown);
        MvcResult result = start(Flux.just(chunk("已有正文")).concatWith(idle));
        assertTrue(subscribed.await(3, TimeUnit.SECONDS));
        assertTrue(registry.cancel("request"));
        String events = finish(result);
        assertEquals(0, cancelled.getCount());
        assertTrue(events.contains("event:cancelled"), events);
        assertFalse(events.contains("event:done"));
        verify(memory).appendAssistantMessage("react_agent_thread", "已有正文", null);
    }

    @Test
    void wrappedCancellationDoesNotBecomeErrorOrDone() throws Exception {
        String events = finish(start(Flux.error(new RuntimeException(new GenerationCancelledException("request")))));
        assertTrue(events.contains("event:cancelled"), events);
        assertFalse(events.contains("event:error"));
        assertFalse(events.contains("event:done"));
    }

    @Test
    void modelFailureSendsOnlyErrorAndStillCleansUp() throws Exception {
        String events = finish(start(Flux.error(new IllegalStateException("模型失败"))));
        assertTrue(events.contains("event:error"), events);
        assertFalse(events.contains("event:done"));
        assertFalse(events.contains("event:cancelled"));
        verify(memory).appendUserMessage("react_agent_thread", "问题");
    }

    @Test
    void failedPersistenceDoesNotPreventCleanup() throws Exception {
        doThrow(new IllegalStateException("写入失败")).when(memory).appendAssistantMessage(any(), any(), any());
        String events = finish(start(Flux.just(chunk("正文"))));
        assertTrue(events.contains("event:done"), events);
        assertFalse(events.contains("event:error"));
    }

    private MvcResult start(Flux<NodeOutput> stream) throws Exception {
        when(agent.stream(eq("问题"), any(RunnableConfig.class))).thenReturn(stream);
        return mvc.perform(get("/chat")).andReturn();
    }

    private String finish(MvcResult result) throws Exception {
        result.getAsyncResult(5000);
        assertEquals(0, registry.size());
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private NodeOutput chunk(String text) {
        StreamingOutput<?> output = mock(StreamingOutput.class);
        when(output.getOutputType()).thenReturn(OutputType.AGENT_MODEL_STREAMING);
        when(output.message()).thenReturn(new AssistantMessage(text));
        return output;
    }
}
