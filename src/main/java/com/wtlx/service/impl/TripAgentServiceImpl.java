package com.wtlx.service.impl;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wtlx.infrastructure.advisor.ConversationMemoryInterceptor;
import com.wtlx.infrastructure.agent.StreamEventRouter;
import com.wtlx.infrastructure.cancel.GenerationCancelService;
import com.wtlx.infrastructure.cancel.GenerationCancelledException;
import com.wtlx.infrastructure.cancel.GenerationHandle;
import com.wtlx.infrastructure.cancel.GenerationRegistry;
import com.wtlx.config.ConversationContextHolder;
import com.wtlx.domain.vo.ThinkingStepVO;
import com.wtlx.domain.vo.TripAnswerVO;
import com.wtlx.domain.vo.TripCardVO;
import com.wtlx.infrastructure.memory.extraction.MemoryExtractionService;
import com.wtlx.infrastructure.memory.support.MemoryConstants;
import com.wtlx.infrastructure.rag.generation.CardSink;
import com.wtlx.service.ConversationMemoryService;
import com.wtlx.service.TripAgentService;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.publisher.SignalType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 旅游规划 Agent 服务实现
 * 基于 SpringAI Alibaba ReactAgent 实现
 * <p>
 * 输出形态：结论正文与思考过程分离。
 * <ul>
 *     <li>{@code event: thinking} — 思考步骤（工具调用 / 检索 / 推理），JSON，按 seq 幂等覆盖</li>
 *     <li>{@code event: delta}    — 结论正文增量，边生成边推送</li>
 *     <li>{@code event: cards}    — 关联游记 / 攻略卡片，JSON 数组；由 RAG 工具检索产出，
 *                                   工具未被调用或未命中则不发。发的是全量集合，覆盖语义</li>
 *     <li>{@code event: done}     — 正常结束，JSON，携带 content / cards / thinking</li>
 *     <li>{@code event: cancelled}— 被取消（用户停止 / 新流挤占），JSON，携带已生成部分</li>
 *     <li>{@code event: error}    — 异常信息</li>
 * </ul>
 * 取消机制（多实例）：
 * <ol>
 *     <li>取消请求可打到任意实例，命中本地注册表则直接中断，否则经 Redis 广播给持有者；</li>
 *     <li>中断手段是 dispose 掉 Flux 订阅，由 Reactor 关闭模型侧流式连接，而不是等下一块文本；</li>
 *     <li>Redis 标记 key 作为 Pub/Sub 丢消息时的兜底，流式循环每 2 秒检查一次；</li>
 *     <li>已生成内容照常落库，前端按 cancelled 事件标记"已停止"。</li>
 * </ol>
 */
@Slf4j
@Service
public class TripAgentServiceImpl implements TripAgentService {

    /**
     * SSE 超时时间：5 分钟
     */
    private static final long SSE_TIMEOUT = 300000L;

    /**
     * Redis 取消标记的兜底检查间隔
     */
    private static final long CANCEL_CHECK_INTERVAL_MS = 2000L;

    /**
     * SSE 心跳间隔：保持连接活跃，并及时感知客户端断开
     */
    private static final long HEARTBEAT_INTERVAL_MS = 15000L;

    @Resource
    private ReactAgent tripReactAgent;

    @Resource
    private ConversationMemoryService memoryService;

    @Resource
    private MemoryExtractionService memoryExtractionService;

    @Resource
    private GenerationRegistry generationRegistry;

    @Resource
    private GenerationCancelService cancelService;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 心跳调度线程池（全实例共享）
     */
    private final ScheduledExecutorService heartbeatExecutor =
            Executors.newScheduledThreadPool(2, r -> {
                Thread thread = new Thread(r);
                thread.setDaemon(true);
                thread.setName("sse-heartbeat-" + thread.threadId());
                return thread;
            });

    @Override
    public SseEmitter chatStream(String message, String threadId, String requestId, Long userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT);
        String conversationId = "react_agent_" + threadId;

        // 1. 新流挤掉同会话的旧流（用户连点时旧流可能在别的实例上，走 Redis 活跃表）
        cancelService.cancelStaleByThreadId(threadId, requestId);

        // 2. 登记生成任务。断开连接只停止推送，显式取消才中断生成。
        AtomicBoolean clientGone = new AtomicBoolean(false);
        GenerationHandle handle = new GenerationHandle(requestId, threadId);
        generationRegistry.register(handle);
        cancelService.markActive(threadId, requestId);

        // 3. 连接断开 / 超时：只做标记，不取消生成
        emitter.onCompletion(() -> markClientGone(clientGone, requestId, "连接关闭"));
        emitter.onError(e -> markClientGone(clientGone, requestId, "连接异常"));
        emitter.onTimeout(() -> markClientGone(clientGone, requestId, "连接超时"));

        // 4. 心跳：既保活，也能在没有文本产出时尽快感知断开
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (handle.isCancelled() || clientGone.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (Exception e) {
                markClientGone(clientGone, requestId, "心跳发送失败");
            }
        }, HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);

        CompletableFuture.runAsync(() -> {
            StringBuilder answer = new StringBuilder();
            Map<Integer, ThinkingStepVO> steps = new LinkedHashMap<>();
            Map<Integer, StringBuilder> reasoning = new LinkedHashMap<>();
            // 工具每次更新都推送本轮完整的卡片列表，前端直接覆盖。
            CardSink cardSink = new CardSink(full -> sendJson(emitter, "cards", full));

            // 先保存提问，即使写入失败也继续生成。
            ConversationContextHolder.setConversationId(conversationId);
            try {
                memoryService.appendUserMessage(conversationId, message);
            } catch (Exception e) {
                log.warn("用户消息落库失败, conversationId: {}", conversationId, e);
            }

            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicReference<SignalType> signal = new AtomicReference<>();
            try {
                RunnableConfig config = RunnableConfig.builder()
                        .threadId(threadId)
                        // 工具和记忆拦截器可能在其他线程执行，随请求传递上下文。
                        .addMetadata(ConversationMemoryInterceptor.CONVERSATION_ID_KEY, conversationId)
                        .addMetadata(CardSink.METADATA_KEY, cardSink)
                        .addMetadata(MemoryConstants.USER_ID_METADATA, userId)
                        .build();

                StreamEventRouter router = new StreamEventRouter(new StreamEventRouter.StreamSink() {
                    @Override
                    public void onThinking(ThinkingStepVO step) {
                        // 推理逐段追加，工具步骤按序号覆盖。
                        if (Boolean.TRUE.equals(step.getAppend())) {
                            reasoning.computeIfAbsent(step.getSeq(), key -> new StringBuilder()).append(step.getText());
                        } else {
                            steps.put(step.getSeq(), step);
                        }
                        sendJson(emitter, "thinking", step);
                    }

                    @Override
                    public void onContent(String chunk) {
                        answer.append(chunk);
                        // 连接已断：正文继续累加（结束后照常落库），只是不再往浏览器推
                        if (!clientGone.get() && !send(emitter, "delta", chunk)) {
                            markClientGone(clientGone, requestId, "正文推送失败");
                        }
                    }
                });

                // 订阅可能异步执行，等流结束后再汇总正文和思考步骤。
                CountDownLatch finishLatch = new CountDownLatch(1);
                long[] lastCheckAt = {System.currentTimeMillis()};
                Disposable disposable = tripReactAgent.stream(message, config)
                        .doOnNext(output -> {
                            // 已被取消：抛异常中断 Flux，Reactor 会取消上游、关闭模型流
                            if (handle.isCancelled()) {
                                throw new GenerationCancelledException(requestId);
                            }
                            // 兜底：低频检查 Redis 标记，覆盖 Pub/Sub 丢消息的情况
                            long now = System.currentTimeMillis();
                            if (now - lastCheckAt[0] >= CANCEL_CHECK_INTERVAL_MS) {
                                lastCheckAt[0] = now;
                                if (cancelService.isMarked(requestId)) {
                                    throw new GenerationCancelledException(requestId);
                                }
                            }
                            router.accept(output);
                        })
                        // 取消订阅不会触发 onComplete，统一在 doFinally 唤醒等待线程。
                        .doFinally(result -> {
                            signal.set(result);
                            finishLatch.countDown();
                        })
                        .subscribe(null, failure::set);
                // 即使用户在订阅建立前点了停止，绑定时也会立即执行取消。
                handle.bindCancelAction(disposable::dispose);

                if (!finishLatch.await(SSE_TIMEOUT, TimeUnit.MILLISECONDS)) {
                    disposable.dispose();
                    throw new TimeoutException("生成超时");
                }
                // 输出解析器暂存的末尾文本，补齐尚未结束的工具步骤。
                router.finish();
            } catch (Exception e) {
                failure.set(e);
            }

            try {
                Throwable error = failure.get();
                // 流内取消走异常通道。超时也会触发 CANCEL，但要保留超时错误。
                boolean cancelled = isCancellation(error) || (error == null && signal.get() == SignalType.CANCEL);
                if (error != null && !cancelled) {
                    log.error("生成失败, requestId: {}", requestId, error);
                    String reason = error.getMessage() == null ? "未知错误" : error.getMessage();
                    send(emitter, "error", "生成失败: " + reason);
                } else {
                    // 推送时只发增量，结束时按步骤序号合并完整推理。
                    reasoning.forEach((seq, text) -> steps.get(seq).setText(text.toString()));
                    TripAnswerVO payload = buildPayload(answer.toString(), new ArrayList<>(steps.values()), cardSink.snapshot());
                    sendJson(emitter, cancelled ? "cancelled" : "done", payload);
                }

                // 停止后也将已有正文和卡片一起保存，重新进入会话时可恢复展示。
                if (!answer.isEmpty()) {
                    memoryService.appendAssistantMessage(conversationId, answer.toString(), toJson(cardSink.snapshot()));
                    if (userId != null) {
                        memoryExtractionService.extractAsync(userId, conversationId);
                    }
                }
            } catch (Exception e) {
                log.error("回复收尾失败, requestId: {}", requestId, e);
            } finally {
                heartbeat.cancel(false);
                ConversationContextHolder.clear();
                generationRegistry.unregister(requestId);
                cancelService.clearActive(threadId, requestId);
                emitter.complete();
            }
        });

        return emitter;
    }

    /**
     * 标记连接已断开：后续不再尝试推送，但生成继续，结束后照常落库
     */
    private void markClientGone(AtomicBoolean clientGone, String requestId, String reason) {
        if (clientGone.compareAndSet(false, true)) {
            log.info("SSE 连接已断开（{}），生成继续并落库, requestId: {}", reason, requestId);
        }
    }

    /**
     * 卡片列表序列化为 JSON；空列表与序列化失败都返回 null（表示该消息无卡片）
     */
    private String toJson(List<TripCardVO> cards) {
        if (cards == null || cards.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(cards);
        } catch (Exception e) {
            log.warn("卡片序列化失败，本次不落库卡片: {}", e.getMessage());
            return null;
        }
    }

    private TripAnswerVO buildPayload(String content, List<ThinkingStepVO> steps, List<TripCardVO> cards) {
        return TripAnswerVO.builder()
                .content(content)
                .cards(cards == null ? List.of() : cards)
                .thinking(steps)
                .build();
    }

    /**
     * 判断流式异常是否由取消引起。
     * <p>
     * 沿 cause 链查找，兼容上层算子（重试、包装类）把取消异常包一层的情况。
     */
    private static boolean isCancellation(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof GenerationCancelledException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    @PreDestroy
    public void shutdownHeartbeatExecutor() {
        heartbeatExecutor.shutdownNow();
    }

    /**
     * 发送文本事件；连接已断开时返回 false，由调用方决定是否取消生成
     */
    private boolean send(SseEmitter emitter, String eventName, String data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
            return true;
        } catch (Exception e) {
            log.debug("SSE 事件发送失败, event: {}, 原因: {}", eventName, e.getMessage());
            return false;
        }
    }

    /**
     * 发送 JSON 事件；序列化失败或连接断开时不影响主流程
     */
    private boolean sendJson(SseEmitter emitter, String eventName, Object payload) {
        try {
            return send(emitter, eventName, objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            log.warn("SSE JSON 事件序列化失败, event: {}", eventName, e);
            return false;
        }
    }
}
