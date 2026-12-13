package com.wtlx.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.wtlx.domain.entity.Travelogue;
import com.wtlx.domain.entity.ThumbsUpRecord;
import com.wtlx.domain.entity.Comment;
import com.wtlx.mapper.ThumbsUpRecordMapper;
import com.wtlx.mapper.TravelogueMapper;
import com.wtlx.service.IThumbsUpRecordService;
import com.wtlx.service.ILikedService;
import com.wtlx.service.ICommentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;

/**
 * 通用点赞记录服务实现类
 *
 * @author 金小梁
 */
@Slf4j
@Service
public class ThumbsUpRecordServiceImpl extends ServiceImpl<ThumbsUpRecordMapper, ThumbsUpRecord> implements IThumbsUpRecordService {

    @Resource
    private ThumbsUpRecordMapper thumbsUpRecordMapper;

    @Resource
    private TravelogueMapper travelogueMapper;

    @Resource
    private ICommentService commentService;

    /**
     * 更新业务表点赞数
     *
     * @param type   点赞类型：blog-游记，comment-评论
     * @param bizId  业务ID
     * @param isLike true-点赞，false-取消点赞
     */
    @Override
    public void asyncUpdateLikeCount(String type, Long bizId, boolean isLike) {
        try {
            if (ILikedService.TYPE_TRAVELOGUE.equals(type)) {
                updateTravelogueLikeCount(bizId, isLike);
            } else if ("comment".equals(type)) {
                updateCommentLikeCount(bizId, isLike);
            }
            log.debug("异步更新{}点赞数，bizId: {}, isLike: {}", type, bizId, isLike);
        } catch (Exception e) {
            log.error("异步更新点赞数失败，type: {}, bizId: {}", type, bizId, e);
        }
    }

    /**
     * 更新游记点赞数
     */
    private void updateTravelogueLikeCount(Long travelogueId, boolean isLike) {
        Travelogue travelogue = travelogueMapper.selectById(travelogueId);
        if (travelogue != null) {
            int liked = travelogue.getLiked() != null ? travelogue.getLiked() : 0;
            liked = isLike ? liked + 1 : Math.max(0, liked - 1);
            travelogue.setLiked(liked);
            travelogueMapper.updateById(travelogue);
        }
    }

    /**
     * 更新评论点赞数
     */
    private void updateCommentLikeCount(Long commentId, boolean isLike) {
        Comment comment = commentService.getById(commentId);
        if (comment != null) {
            int liked = comment.getLiked() != null ? comment.getLiked() : 0;
            liked = isLike ? liked + 1 : Math.max(0, liked - 1);
            comment.setLiked(liked);
            commentService.updateById(comment);
        }
    }

    /**
     * 保存或更新点赞记录（用于定时任务持久化）
     *
     * @param type   点赞类型
     * @param bizId  业务ID
     * @param userId 用户ID
     * @param status 状态：1-点赞，0-取消点赞
     */
    @Override
    public void saveOrUpdateLikeRecord(String type, Long bizId, Long userId, Integer status) {
        QueryWrapper<ThumbsUpRecord> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("type", type)
                .eq("biz_id", bizId)
                .eq("user_id", userId);

        ThumbsUpRecord existing = thumbsUpRecordMapper.selectOne(queryWrapper);

        if (existing != null) {
            existing.setStatus(status);
            existing.setUpdateTime(LocalDateTime.now());
            thumbsUpRecordMapper.updateById(existing);
        } else if (status == 1) {
            ThumbsUpRecord record = new ThumbsUpRecord();
            record.setType(type);
            record.setBizId(bizId);
            record.setUserId(userId);
            record.setStatus(status);
            record.setCreateTime(LocalDateTime.now());
            record.setUpdateTime(LocalDateTime.now());
            thumbsUpRecordMapper.insert(record);
        }
    }
}
