package com.wtlx.service.impl;

import com.wtlx.domain.dto.FeedPage;
import com.wtlx.domain.entity.Travelogue;
import com.wtlx.infrastructure.cache.TravelogueFeedCache;
import com.wtlx.infrastructure.cache.TravelogueFeedCache.Batch;
import com.wtlx.mapper.TravelogueMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelogueServiceImplTest {
    private final TravelogueServiceImpl service = spy(new TravelogueServiceImpl());
    private final TravelogueMapper mapper = mock(TravelogueMapper.class);
    private final Map<Long, Batch> batches = new HashMap<>();
    private final LocalDateTime time = LocalDateTime.of(2026, 1, 1, 12, 0);

    @BeforeEach
    void setup() {
        TravelogueFeedCache cache = mock(TravelogueFeedCache.class);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "feedCache", cache);
        when(cache.get(any(), any())).thenAnswer(call -> batches.get(call.getArgument(1)));
        when(cache.save(any(), any(), anyList(), any())).thenAnswer(call -> {
            Travelogue boundary = call.getArgument(3);
            Batch batch = new Batch(call.getArgument(2), boundary == null ? null : boundary.getCreateTime(),
                    boundary == null ? null : boundary.getId());
            batches.put(call.getArgument(1), batch);
            return batch;
        });
        // 模拟按主键回表时数据库返回的顺序与精排不同。
        doAnswer(call -> {
            Collection<Long> ids = call.getArgument(0);
            return ids.stream().sorted().map(id -> new Travelogue().setId(id)).toList();
        }).when(service).listByIds(anyCollection());
    }

    @Test
    void ranksAllHundredOnceAndContinuesFromTimeBoundary() {
        List<Travelogue> rows = rows(101);
        rows.get(99).setComments(50);
        rows.getLast().setLiked(100);
        when(mapper.selectList(any())).thenReturn(rows).thenReturn(List.of(rows.getLast()));

        FeedPage page = first(10);
        assertEquals(2L, page.getList().getFirst().getId());
        assertEquals(101L, page.getList().get(1).getId());
        Set<Long> shown = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            if (i > 0) page = next(page, 10);
            assertEquals(10, page.getList().size());
            page.getList().forEach(item -> assertTrue(shown.add(item.getId())));
        }
        verify(mapper, times(1)).selectList(any());
        assertEquals(time, page.getLastCreateTime());
        assertEquals(2L, page.getLastId());
        assertTrue(page.getSeenIds().isEmpty());
        page = next(page, 10);
        assertEquals(List.of(1L), ids(page));
        assertFalse(page.getHasMore());
        verify(mapper, times(2)).selectList(any());
    }

    @Test
    void expiryReranksWithoutRepeatingReadItems() {
        List<Travelogue> rows = rows(4);
        when(mapper.selectList(any())).thenReturn(rows);
        FeedPage page = first(2);
        assertEquals(List.of(4L, 3L), ids(page));
        batches.clear();
        rows.getLast().setLiked(20);
        FeedPage last = next(page, 2);
        assertEquals(List.of(1L, 2L), ids(last));
        assertFalse(last.getHasMore());
        verify(mapper, times(2)).selectList(any());
    }

    @Test
    void pageCanSpanTwoBatches() {
        List<Travelogue> rows = rows(101);
        when(mapper.selectList(any())).thenReturn(rows).thenReturn(List.of(rows.getLast()));
        FeedPage page = next(next(first(49), 49), 49);
        assertEquals(List.of(3L, 2L, 1L), ids(page));
        assertFalse(page.getHasMore());
    }

    @Test
    void emptyFeedHasNoNextPage() {
        when(mapper.selectList(any())).thenReturn(List.of());
        FeedPage page = first(10);
        assertTrue(page.getList().isEmpty());
        assertFalse(page.getHasMore());
    }

    @Test
    void likesAndCommentsContributeEqually() {
        assertEquals(5L, TravelogueRanking.score(new Travelogue().setLiked(3).setComments(2)));
    }

    private List<Travelogue> rows(int count) {
        return LongStream.range(0, count).mapToObj(i -> new Travelogue().setId(count - i).setCreateTime(time)).toList();
    }

    private List<Long> ids(FeedPage page) {
        return page.getList().stream().map(Travelogue::getId).toList();
    }

    private FeedPage first(int size) {
        return (FeedPage) service.queryHotTravelogueByCursor(null, null, List.of(), size).getData();
    }

    private FeedPage next(FeedPage page, int size) {
        return (FeedPage) service.queryHotTravelogueByCursor(page.getLastCreateTime(), page.getLastId(),
                page.getSeenIds(), size).getData();
    }
}
