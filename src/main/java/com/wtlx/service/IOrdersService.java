package com.wtlx.service;

import com.wtlx.domain.dto.Result;
import com.wtlx.domain.entity.Orders;
import com.baomidou.mybatisplus.extension.service.IService;

public interface IOrdersService extends IService<Orders> {

    Result queryUserTicketOrders(Integer page, Integer size);

    Result cancelTicketOrder(Long id);

    Result getOrderDetail(Long id);
}
