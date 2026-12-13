package com.wtlx.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.wtlx.domain.entity.Comment;
import com.wtlx.domain.entity.User;
import com.wtlx.mapper.CommentMapper;
import com.wtlx.mapper.UserMapper;
import com.wtlx.service.ICommentService;
import com.wtlx.domain.vo.CommentVO;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class CommentServiceImpl extends ServiceImpl<CommentMapper, Comment> implements ICommentService {

    @Autowired
    private UserMapper userMapper;

    @Override
    public List<CommentVO> listByTravelogueId(Long travelogueId) {
        QueryWrapper<Comment> wrapper = new QueryWrapper<>();
        wrapper.eq("blog_id", travelogueId)
                .orderByAsc("create_time");
        List<Comment> comments = this.list(wrapper);

        List<CommentVO> voList = new ArrayList<>();
        for (Comment comment : comments) {
            CommentVO vo = new CommentVO();
            BeanUtils.copyProperties(comment, vo);
            User user = userMapper.selectById(comment.getUserId());
            if (user != null) {
                vo.setUserName(user.getNickName());
                vo.setUserIcon(user.getIcon());
                vo.setUserLevel(2);
            }
            voList.add(vo);
        }
        return voList;
    }

    @Override
    public boolean saveComment(Comment comment) {
        comment.setCreateTime(LocalDateTime.now());
        comment.setUpdateTime(LocalDateTime.now());
        comment.setStatus(0);
        if (comment.getParentId() == null) comment.setParentId(0L);
        if (comment.getAnswerId() == null) comment.setAnswerId(0L);
        return this.save(comment);
    }
}