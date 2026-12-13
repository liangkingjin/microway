package com.wtlx.domain.dto;

import com.wtlx.domain.entity.Travelogue;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;

/** 推荐流的一页游记。 */
@Value
public class FeedPage {
    List<Travelogue> list;
    Boolean hasMore;
    LocalDateTime lastCreateTime;
    Long lastId;
    List<Long> seenIds;

    public static FeedPage last(List<Travelogue> list) {
        return new FeedPage(list, false, null, null, List.of());
    }
}
