package com.wtlx.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wtlx.domain.dto.FeedPage;
import com.wtlx.infrastructure.cache.TravelogueFeedCache;
import com.wtlx.infrastructure.cache.TravelogueFeedCache.Batch;
import com.wtlx.domain.dto.Result;
import com.wtlx.domain.dto.ScrollResult;
import com.wtlx.domain.dto.UserDTO;
import com.wtlx.domain.entity.Travelogue;
import com.wtlx.domain.entity.Follow;
import com.wtlx.domain.entity.Comment;
import com.wtlx.domain.entity.User;
import com.wtlx.mapper.TravelogueMapper;
import com.wtlx.service.ITravelogueService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.wtlx.service.ILikedService;
import com.wtlx.service.IFollowService;
import com.wtlx.service.ICommentService;
import com.wtlx.service.IUserService;
import com.wtlx.utils.RedisConstants;
import com.wtlx.utils.UserHolder;
import com.wtlx.infrastructure.mq.message.RagDocIndexMessage;
import com.wtlx.infrastructure.mq.producer.RagDocIndexProducer;
import com.wtlx.infrastructure.rag.RagDocType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;


@Service
public class TravelogueServiceImpl extends ServiceImpl<TravelogueMapper, Travelogue> implements ITravelogueService {
    @Resource
    private IUserService userService;
    @Resource
    private IFollowService followService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private ICommentService commentService;
    @Resource
    private ILikedService likedService;
    @Resource
    private RagDocIndexProducer ragDocIndexProducer;

    @Resource
    private TravelogueFeedCache feedCache;

    private static final int BATCH_SIZE = 100;
    private static final int MAX_FEED_SIZE = 50;

    /**
     * 根据id查询游记
     * @param id
     * @return
     */
    @Override
    public Result queryTravelogueById(Long id) {
        //查询游记
        Travelogue travelogue = getById(id);
        if (travelogue == null){
            return Result.fail("游记不存在");
        }
        fillTravelogueDetails(List.of(travelogue));
        return Result.ok(travelogue);
    }

    /**
     * 点赞游记
     * 使用Redis ZSet存储点赞用户ID，通过定时任务同步到数据库
     * @return
     */
    @Override
    public Result likeTravelogue(Long id) {
        // 1.获取登录用户
        Long userId = UserHolder.getUser().getId();

        // 2.调用点赞服务执行点赞/取消点赞操作
        // 使用Redis ZSet存储，点赞数存储在Redis中
        boolean isLike = likedService.like(ILikedService.TYPE_TRAVELOGUE, id, userId);

        // 3.返回点赞结果
        return Result.ok(isLike);
    }

    /** 按时间召回一批，按推荐分排好后再分页。 */
    @Override
    public Result queryHotTravelogueByCursor(LocalDateTime lastCreateTime, Long lastId,
                                             List<Long> seenIds, Integer pageSize) {
        int size = Math.clamp(pageSize, 1, MAX_FEED_SIZE);
        // 固定首批的时间上界，缓存过期后仍从同一位置召回。
        if (lastCreateTime == null) {
            lastCreateTime = LocalDateTime.now().withNano(0).plusSeconds(1);
        }
        Set<Long> seen = new LinkedHashSet<>(seenIds);
        List<Travelogue> page = new ArrayList<>(size);

        while (page.size() < size) {
            Batch batch = feedCache.get(lastCreateTime, lastId);
            if (batch == null) {
                batch = recallAndRank(lastCreateTime, lastId);
            }
            if (batch.getIds().isEmpty()) {
                return Result.ok(FeedPage.last(page));
            }

            // 缓存重建后排名可能变化，按已读 ID 过滤，避免使用旧排名跳过新内容。
            List<Long> remaining = batch.getIds().stream().filter(id -> !seen.contains(id)).toList();
            List<Long> ids = remaining.stream().limit(size - page.size()).toList();
            if (!ids.isEmpty()) {
                page.addAll(loadInOrder(ids));
                seen.addAll(ids);
            }
            if (ids.size() == remaining.size()) {
                if (batch.getNextId() == null) {
                    return Result.ok(FeedPage.last(page));
                }
                lastCreateTime = batch.getNextTime();
                lastId = batch.getNextId();
                seen.clear();
            }
        }
        return Result.ok(new FeedPage(page, true, lastCreateTime, lastId, new ArrayList<>(seen)));
    }

    private Batch recallAndRank(LocalDateTime lastCreateTime, Long lastId) {
        QueryWrapper<Travelogue> query = new QueryWrapper<>();
        query.select("id", "create_time", "liked", "comments");
        query.and(q -> {
            q.lt("create_time", lastCreateTime);
            if (lastId != null) {
                q.or(sameTime -> sameTime.eq("create_time", lastCreateTime).lt("id", lastId));
            }
        });
        query.orderByDesc("create_time", "id").last("LIMIT " + (BATCH_SIZE + 1));
        List<Travelogue> rows = baseMapper.selectList(query);
        boolean hasNextBatch = rows.size() > BATCH_SIZE;
        List<Travelogue> candidates = new ArrayList<>(hasNextBatch ? rows.subList(0, BATCH_SIZE) : rows);
        // 先记住时间序的边界，第 100 条也参与精排，可以出现在第一页。
        Travelogue boundary = hasNextBatch ? candidates.getLast() : null;
        TravelogueRanking.rank(candidates);
        List<Long> ids = candidates.stream().map(Travelogue::getId).toList();
        return feedCache.save(lastCreateTime, lastId, ids, boundary);
    }

    private List<Travelogue> loadInOrder(List<Long> ids) {
        Map<Long, Travelogue> byId = listByIds(ids).stream()
                .collect(Collectors.toMap(Travelogue::getId, item -> item));
        List<Travelogue> ordered = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        fillTravelogueDetails(ordered);
        return ordered;
    }

    private void fillTravelogueDetails(List<Travelogue> travelogues) {
        fillAuthors(travelogues);
        travelogues.forEach(this::isTravelogueLiked);
    }

    /**
     * 批量填充作者头像与昵称。作者已注销时保留游记本身，不能整页失败。
     */
    private void fillAuthors(List<Travelogue> travelogues) {
        if (travelogues == null || travelogues.isEmpty()) {
            return;
        }
        Set<Long> authorIds = travelogues.stream().map(Travelogue::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (authorIds.isEmpty()) {
            return;
        }
        Map<Long, User> authors = userService.listByIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        travelogues.forEach(travelogue -> {
            User author = authors.get(travelogue.getUserId());
            if (author != null) {
                travelogue.setIcon(author.getIcon());
                travelogue.setName(author.getNickName());
            }
        });
    }

    /**
     * 点赞列表查询
     * @param id
     * @return
     */
    @Override
    public Result queryTravelogueLikes(Long id) {
        // 使用set查询点赞用户列表
        String key = RedisConstants.TRAVELOGUE_LIKED_USER_KEY + id;
        // 查询所有点赞用户
        Set<String> members = stringRedisTemplate.opsForSet().members(key);
        if (members == null || members.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        // 解析出其中的用户id
        List<Long> ids = members.stream().map(Long::valueOf).collect(Collectors.toList());
        String idStr = StrUtil.join(",", ids);
        // 根据用户id查询用户
        List<UserDTO> userDTOS = userService.query()
                .in("id", ids).last("order by field(id," + idStr + ")").list()
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
        // 返回UserDTO集合
        return Result.ok(userDTOS);
    }

    /**
     * 发布游记并更新粉丝的关注信息流
     * @param travelogue
     * @return
     */
    @Override
    public Result saveTravelogue(Travelogue travelogue) {
        //1.获取登录用户
        Long userId = UserHolder.getUser().getId();
        travelogue.setUserId(userId);
        //2.保存游记
        boolean isSuccess = save(travelogue);
        if(!isSuccess){
            return Result.fail("发布游记失败");
        }
        //3.查询该用户的所有粉丝
        List<Follow> follows = followService.query().eq("follow_user_id", userId).list();
        //4.向所有粉丝推送游记 ID
        for (Follow follow : follows) {
            //4.1获取粉丝的id
            Long followUserId = follow.getUserId();
            //4.2推送到redis，并添加时间戳
            String key=RedisConstants.FEED_KEY+followUserId;
            stringRedisTemplate.opsForZSet().add(key,travelogue.getId().toString(),System.currentTimeMillis());
        }
        // 5. 返回 id（RAG 向量索引改由 MQ 异步处理，不阻塞发布流程）
        ragDocIndexProducer.sendAfterCommit(new RagDocIndexMessage("PUBLISHED", RagDocType.TRAVELOGUE, travelogue.getId()));
        return Result.ok(travelogue.getId());
    }

    /**
     * 分页查询关注作者的游记
     * @param max
     * @param offset
     * @return
     */
    @Override
    public Result queryFollowedTravelogues(Long max, Integer offset) {
        //1.获取当前用户
        Long userId = UserHolder.getUser().getId();
        //2.查询收件箱
        String key=RedisConstants.FEED_KEY+userId;
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet().reverseRangeByScoreWithScores(key, 0, max, offset, 5);
        //3.非空判断
        if(typedTuples==null||typedTuples.isEmpty()){
            return Result.ok();
        }
        //4.解析数据
        List<Long> ids = new ArrayList<>(typedTuples.size());
        long minTime=0;
        int os=1;
        for (ZSetOperations.TypedTuple<String> tuple : typedTuples) {
            //4.1获取id
            ids.add(Long.valueOf(tuple.getValue()));
            //4.2获取分数
            long time = tuple.getScore().longValue();
            if(time==minTime){
                // 当前时间等于最小时间，偏移量+1
                os++;
            }else {
                // 当前时间不等于最小时间，更新覆盖最小时间，重置偏移量为1
                minTime=time;
                os=1;
            }
        }
        ScrollResult scrollResult = ScrollResult.builder()
                .list(loadInOrder(ids))
                .offset(os)
                .minTime(minTime)
                .build();
        return Result.ok(scrollResult);
    }

    /**
     * 删除游记
     * @param id 游记ID
     * @return 删除结果
     */
    @Override
    public Result deleteTravelogue(Long id) {
        // 获取当前登录用户
        Long userId = UserHolder.getUser().getId();
        // 查询游记
        Travelogue travelogue = getById(id);
        if (travelogue == null) {
            return Result.fail("游记不存在");
        }
        // 只能删除自己的游记
        if (!travelogue.getUserId().equals(userId)) {
            return Result.fail("无权限删除该游记");
        }

        // 1. 删除游记相关评论
        commentService.remove(new QueryWrapper<Comment>().eq("blog_id", id));

        // 2. 删除游记相关点赞记录（Redis）
        // 2.1 删除用户Set
        String likeUserKey = RedisConstants.TRAVELOGUE_LIKED_USER_KEY + id;
        stringRedisTemplate.delete(likeUserKey);
        // 2.2 从聚合ZSet中移除该游记的点赞数
        stringRedisTemplate.opsForZSet().remove(RedisConstants.TRAVELOGUE_LIKED_COUNT_KEY, id.toString());

        // 3. 删除游记
        boolean removed = removeById(id);
        if (removed) {
            // 同步清理该游记在向量库中的切片，避免已删除内容仍被检索到
            ragDocIndexProducer.sendAfterCommit(new RagDocIndexMessage("DELETED", RagDocType.TRAVELOGUE, id));
            return Result.ok("删除成功");
        } else {
            return Result.fail("删除失败");
        }
    }

    /**
     * 查询游记是否被点赞
     * 使用LikedService从Redis中查询点赞状态
     * @param travelogue
     */
    private void isTravelogueLiked(Travelogue travelogue){
        // 1. 获取登录用户
        UserDTO user = UserHolder.getUser();
        if(user == null) {
            // 用户未登录，无需查询是否点赞
            return;
        }
        Long userId = user.getId();

        // 2. 使用LikedService查询用户是否点赞过
        boolean isLiked = likedService.isLiked(ILikedService.TYPE_TRAVELOGUE, travelogue.getId(), userId);
        travelogue.setIsLike(isLiked);
    }
}
