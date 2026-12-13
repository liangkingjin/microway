package com.wtlx.controller;


import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wtlx.domain.dto.Result;
import com.wtlx.domain.dto.UserDTO;
import com.wtlx.domain.entity.Travelogue;
import com.wtlx.service.ITravelogueService;
import com.wtlx.utils.SystemConstants;
import com.wtlx.utils.UserHolder;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author 金小梁
 * @since 2025-3-26
 */
@Api(tags = "游记模块接口")
@RestController
@RequestMapping({"/travelogue", "/blog"})
public class TravelogueController {

    @Resource
    private ITravelogueService travelogueService;

    /**
     * 发布游记
     * @param travelogue
     * @return
     */
    @ApiOperation("发布游记")
    @PostMapping
    public Result saveTravelogue(@RequestBody Travelogue travelogue) {
        return travelogueService.saveTravelogue(travelogue);
    }

    /**
     * 点赞
     * @param id
     * @return
     */
    @PutMapping("/like/{id}")
    @ApiOperation("点赞")
    public Result likeTravelogue(@PathVariable("id") Long id) {
        return travelogueService.likeTravelogue(id);
    }

    @GetMapping("/of/me")
    public Result queryMyTravelogues(@RequestParam(value = "current", defaultValue = "1") Integer current) {
        // 获取登录用户
        UserDTO user = UserHolder.getUser();
        // 根据用户查询
        Page<Travelogue> page = travelogueService.query()
                .eq("user_id", user.getId()).page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Travelogue> records = page.getRecords();
        return Result.ok(records);
    }

    @GetMapping("/hot/cursor")
    @ApiOperation("分页查询推荐游记")
    public Result queryHotTravelogueCursor(
            @RequestParam(value = "lastCreateTime", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime lastCreateTime,
            @RequestParam(value = "lastId", required = false) Long lastId,
            @RequestParam(value = "seenIds", defaultValue = "") List<Long> seenIds,
            @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize) {
        return travelogueService.queryHotTravelogueByCursor(lastCreateTime, lastId, seenIds, pageSize);
    }

    /**
     * 查询游记详情
     * @param id
     * @return
     */
    @GetMapping("/{id}")
    @ApiOperation("查询游记详情")
    public Result queryTravelogueById(@PathVariable Long id){
        return travelogueService.queryTravelogueById(id);
    }

    /**
     * 点赞列表查询
     * @param id
     * @return
     */
    @ApiOperation("点赞列表查询")
    @GetMapping("/likes/{id}")
    public Result queryTravelogueLikes(@PathVariable Long id) {
        return travelogueService.queryTravelogueLikes(id);
    }

    /**
     * 按作者 ID 查询游记
     * @param current
     * @param id
     * @return
     */
    @GetMapping("/of/user")
    public Result queryTraveloguesByUserId(
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam("id") Long id) {
        // 根据用户查询
        Page<Travelogue> page = travelogueService.query()
                .eq("user_id", id).page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Travelogue> records = page.getRecords();
        return Result.ok(records);
    }

    /**
     * 分页查询关注作者的游记
     * @param max
     * @param offset
     * @return
     */
    @ApiOperation("分页查询关注作者的游记")
    @GetMapping("/of/follow")
    public Result queryFollowedTravelogues(
            @RequestParam("lastId") Long max,@RequestParam(value = "offset",defaultValue = "0") Integer offset
    ){
        return travelogueService.queryFollowedTravelogues(max,offset);
    }

    /**
     * 删除游记
     * @param id 游记ID
     * @return 删除结果
     */
    @DeleteMapping("/{id}")
    @ApiOperation("删除游记")
    public Result deleteTravelogue(@PathVariable("id") Long id) {
        return travelogueService.deleteTravelogue(id);
    }


}
