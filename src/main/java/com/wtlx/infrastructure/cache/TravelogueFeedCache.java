package com.wtlx.infrastructure.cache;

import com.wtlx.domain.entity.Travelogue;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** 缓存一批游记的精排顺序和下一批的召回边界。 */
@Component
@RequiredArgsConstructor
public class TravelogueFeedCache {
    private static final int TTL_SECONDS = 600;
    private final StringRedisTemplate redis;

    // 并发召回时只发布第一份结果，排名和过期时间一起生效。
    private static final DefaultRedisScript<List> SAVE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then
                redis.call('ZADD', KEYS[1], unpack(ARGV, 2))
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return redis.call('ZRANGE', KEYS[1], 0, -1)
            """, List.class);

    public Batch get(LocalDateTime time, Long id) {
        return decode(redis.opsForZSet().range(key(time, id), 0, -1));
    }

    public Batch save(LocalDateTime time, Long id, List<Long> ids, Travelogue boundary) {
        // 第 0 位保存时间游标，游记从第 1 位开始，用名次作分值保持同分顺序。
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(TTL_SECONDS));
        args.add("0");
        args.add(boundary == null ? "end" : boundary.getCreateTime() + "|" + boundary.getId());
        for (int i = 0; i < ids.size(); i++) {
            args.add(String.valueOf(i + 1));
            args.add(ids.get(i).toString());
        }
        return decode(redis.execute(SAVE, List.of(key(time, id)), args.toArray()));
    }

    private String key(LocalDateTime time, Long id) {
        return "feed:travelogue:" + time + (id == null ? "" : ":" + id);
    }

    private Batch decode(Collection<String> members) {
        if (members.isEmpty()) {
            return null;
        }
        List<String> entries = new ArrayList<>(members);
        String boundary = entries.removeFirst();
        List<Long> ids = entries.stream().map(Long::valueOf).toList();
        if ("end".equals(boundary)) {
            return new Batch(ids, null, null);
        }
        String[] parts = boundary.split("\\|");
        return new Batch(ids, LocalDateTime.parse(parts[0]), Long.valueOf(parts[1]));
    }

    @Value
    public static class Batch {
        List<Long> ids;
        LocalDateTime nextTime;
        Long nextId;
    }
}
