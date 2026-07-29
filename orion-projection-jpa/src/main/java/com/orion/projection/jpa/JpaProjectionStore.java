package com.orion.projection.jpa;

import com.orion.projection.TransactionalProjectionStore;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/**
 * JPA 同库同事务 {@link TransactionalProjectionStore} 实现（C2 参考实现）。
 *
 * <p>同事务强一致（ADR-0006 §2.6：{@code LOCAL} + {@link com.orion.projection.ProjectionDispatchPhase#IN_TRANSACTION}）：
 * {@link #storeInTransaction(Object)} 在当前命令事务内经 {@link EntityManager#persist} 持久化读模型实体（与写模型同库同事务）；
 * 命令回滚则读模型无脏写（C2 Testcontainers MySQL 验证事务边界--命令回滚时读模型无脏写）。</p>
 *
 * <p>读模型表由使用方业务定义（JPA {@code @Entity}），框架不预置具体表。{@code T} 须为 JPA 实体类型；
 * 投影实现于 {@code Projection.on(event)} 内构造读模型实体并调本方法。更新场景（detached 实体）可由投影实现
 * 直接经其 {@link EntityManager} 处理（{@code merge}），本参考实现只承载新增 {@code persist} 契约。</p>
 *
 * <p><b>不实现 {@link com.orion.projection.ProjectionCheckpointStore}</b>（异步 checkpoint-only，C3a 独立端口）。
 * 异步路径由 {@code Projection#on(...)} 写读模型，并由
 * {@link com.orion.projection.ProjectionCheckpointStore#checkpoint(com.orion.projection.ProjectionCheckpoint)}
 * 持久化位点；本类仅承载同步同事务写契约（TransactionalProjectionStore）。</p>
 *
 * @param <T> 读模型实体类型（JPA {@code @Entity}）
 * @since 2.1-C2
 */
@RequiredArgsConstructor
public class JpaProjectionStore<T> implements TransactionalProjectionStore<T> {

    private final EntityManager entityManager;

    @Override
    public void storeInTransaction(T readModelChange) {
        entityManager.persist(readModelChange);
    }
}
