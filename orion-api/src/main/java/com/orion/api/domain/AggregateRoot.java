package com.orion.api.domain;

import java.time.Instant;

/**
 * 聚合根接口——纯业务契约，零基础设施依赖。
 *
 * <p>实现类（如 {@code orion-core} 中的 JPA 子类）由基础设施层
 * 提供持久化、乐观锁、审计等跨切面能力。</p>
 *
 * @param <ID> 聚合标识类型
 */
public interface AggregateRoot<ID extends EntityId> {

    /** 聚合标识 */
    ID getId();

    /** 创建时间 */
    Instant getCreatedAt();

    /** 更新时间 */
    Instant getUpdatedAt();

    /** 聚合当前版本（乐观锁） */
    Long getVersion();

    /** 清空未提交的领域事件 */
    void clearEvents();

    /** 是否有未提交的领域事件 */
    boolean hasEvents();
}