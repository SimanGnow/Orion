package com.orion.example.domain;

import com.orion.core.domain.DomainRepository;

/**
 * 订单仓储接口
 */
public interface OrderRepository extends DomainRepository<Order, OrderId> {
}
