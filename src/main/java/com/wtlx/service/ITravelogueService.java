package com.wtlx.service;

import com.wtlx.domain.dto.Result;
import com.wtlx.domain.entity.Travelogue;
import com.baomidou.mybatisplus.extension.service.IService;

import java.time.LocalDateTime;
import java.util.List;


public interface ITravelogueService extends IService<Travelogue> {

    /**
     * 查询游记详情
     * @param id
     * @return
     */
    Result queryTravelogueById(Long id);

    /**
     * 点赞
     * @return
     */
    Result likeTravelogue(Long id);

    /** 按批次时间边界召回，批内按已读游记 ID 续翻。 */
    Result queryHotTravelogueByCursor(LocalDateTime lastCreateTime, Long lastId, List<Long> seenIds, Integer pageSize);

    /**
     * 点赞列表查询
     * @param id
     * @return
     */
    Result queryTravelogueLikes(Long id);

    /**
     * 发布游记
     * @param travelogue
     * @return
     */
    Result saveTravelogue(Travelogue travelogue);

    /**
     * 分页查询关注作者的游记
     * @param max
     * @param offset
     * @return
     */
    Result queryFollowedTravelogues(Long max, Integer offset);

    Result deleteTravelogue(Long id);
}
