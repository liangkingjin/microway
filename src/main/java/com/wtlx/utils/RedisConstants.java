package com.wtlx.utils;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_USER_KEY = "login:token:";
    public static final Long LOGIN_USER_TTL = 36000L;

    /**
     * 游记点赞用户集合（Set）- 用于快速判断用户是否点赞
     * key格式：liked:blog:user:{travelogueId}
     * value：用户ID集合
     */
    public static final String TRAVELOGUE_LIKED_USER_KEY = "liked:blog:user:";

    /**
     * 游记点赞数量聚合ZSet（按业务类型聚合）
     * key格式：likes:blog
     * member：实体ID（如游记ID）
     * score：点赞数量
     */
    public static final String TRAVELOGUE_LIKED_COUNT_KEY = "likes:blog";

    /**
     * 评论点赞用户集合（Set）
     */
    public static final String COMMENT_LIKED_USER_KEY = "liked:comment:user:";

    /**
     * 评论点赞数量聚合ZSet
     */
    public static final String COMMENT_LIKED_COUNT_KEY = "likes:comment";

    /**
     * 游记点赞用户集合（Set）
     */
    public static final String TRAVEL_LIKED_USER_KEY = "liked:travel:user:";

    /**
     * 游记点赞数量聚合ZSet
     */
    public static final String TRAVEL_LIKED_COUNT_KEY = "likes:travel";

    public static final String FEED_KEY = "feed:";
}
