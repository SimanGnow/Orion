package com.orion.projection;

/**
 * 同事务写持久化契约（同步通道）--{@link ProjectionStore} 端口家族的同步子接口。
 *
 * <p>{@code LOCAL} 或 {@code LOCAL_FIRST} 的 local 腿，绑定 {@code IN_TRANSACTION}（ADR-0006 §2.6 轴二 ProjectionDispatchPhase）：投影写与写模型<b>同事务</b>，命令提交即读模型可见，
 * 投影失败回滚写模型。不提交 checkpoint（同步强一致通道不用位点续传）。由 C2 同库 JPA 实现承载
 * （{@code orion-projection-jpa.JpaProjectionStore} 实现本接口）。</p>
 *
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see ProjectionStore
 */
public interface TransactionalProjectionStore<T> extends ProjectionStore<T> {

    /**
     * 在当前命令事务内持久化读模型变更，无 checkpoint。
     *
     * <p>事务边界由绑定层保证（与写模型同事务）；投影实现于 {@link Projection#on} 内调用本方法。
     * 命令回滚则读模型无脏写（C2 Testcontainers 验证事务边界）。</p>
     *
     * @param readModelChange 读模型变更
     */
    void storeInTransaction(T readModelChange);
}
