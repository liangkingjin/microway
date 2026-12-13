package com.wtlx.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.wtlx.domain.entity.Comment;
import com.wtlx.domain.vo.CommentVO;

import java.util.List;

public interface ICommentService extends IService<Comment> {
    List<CommentVO> listByTravelogueId(Long travelogueId);

    boolean saveComment(Comment comment);
}