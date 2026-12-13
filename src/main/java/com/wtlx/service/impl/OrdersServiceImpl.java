package com.wtlx.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wtlx.domain.dto.Result;
import com.wtlx.domain.entity.Orders;
import com.wtlx.mapper.OrdersMapper;
import com.wtlx.service.IOrdersService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.wtlx.utils.UserHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单表服务实现类
 * @author 金小梁
 * @since 2025-04-03
 */
@Service
public class OrdersServiceImpl extends ServiceImpl<OrdersMapper, Orders> implements IOrdersService {

    /**
     * 分页查询用户门票订单
     *
     * @param page 页码
     * @param size 每页数量
     * @return Result
     */
    @Override
    public Result queryUserTicketOrders(Integer page, Integer size) {
        // 1.获取当前用户ID
        Long userId = UserHolder.getUser().getId();

        // 2.构建分页查询条件
        Page<Orders> p = new Page<>(page, size);
        LambdaQueryWrapper<Orders> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Orders::getUserId, userId)
                .orderByDesc(Orders::getOrderTime);

        // 3.执行查询并返回结果
        Page<Orders> result = this.page(p, wrapper);
        return Result.ok(result.getRecords());
    }

    /**
     * 取消门票订单
     *
     * @param id 订单ID
     * @return Result
     */
    @Override
    @Transactional
    public Result cancelTicketOrder(Long id) {
        // 1.查询订单是否存在
        Orders order = this.getById(id);
        if (order == null) {
            return Result.fail("订单不存在");
        }

        // 2.检查订单状态，只有待支付状态(0)可以取消
        if (order.getOrderStatus() != 0) {
            return Result.fail("当前状态不可取消");
        }

        // 3.更新订单状态为已取消(2)
        order.setOrderStatus(2);
        return this.updateById(order) ? Result.ok() : Result.fail("取消失败");
    }

    /**
     * 获取订单详情
     *
     * @param id 订单ID
     * @return Result
     */
    @Override
    public Result getOrderDetail(Long id) {
        // 1.获取当前用户ID
        Long userId = UserHolder.getUser().getId();

        // 2.查询订单
        Orders order = this.getById(id);
        if (order == null) {
            return Result.fail("订单不存在");
        }

        // 3.验证订单归属
        if (!order.getUserId().equals(userId)) {
            return Result.fail("无权查看此订单");
        }

        // 4.返回订单数据
        return Result.ok(order);
    }

}
