package com.wtlx.service.impl;

import com.wtlx.domain.entity.Travelogue;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** 游记精排，互动次数相同时保留发布时间和 ID 的倒序。 */
final class TravelogueRanking {

    private TravelogueRanking() {}

    static void rank(List<Travelogue> candidates) {
        candidates.sort(Comparator.comparingLong(TravelogueRanking::score).reversed());
    }

    static long score(Travelogue travelogue) {
        long likes = Objects.requireNonNullElse(travelogue.getLiked(), 0);
        long comments = Objects.requireNonNullElse(travelogue.getComments(), 0);
        return likes + comments;
    }
}
