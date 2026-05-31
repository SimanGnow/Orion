package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

/**
 * 应用实例 worker_id 生成器。
 * <p>
 * P0-4 起：所有需要 worker_id 的组件（{@code EventPublisherListener} /
 * {@code CompensationExecutor} / {@code CompensationStartupRecovery}）通过本接口获取
 * <b>JVM 范围内一致</b>的 worker_id，确保同一实例的所有 PROCESSING 写入归属同一身份。
 * <p>
 * worker_id 形式：{@code ${HOSTNAME}#${UUID}}，对齐
 * {@code doc/project-refactor-plan/04-data-layer.md §2.2}。
 */
@Deprecated
public interface WorkerIdGenerator {

    /**
     * 返回当前 JVM 的 worker_id。
     * 同一实例多次调用必须返回相同值。
     */
    String currentWorkerId();

    /**
     * 返回当前 JVM 的 hostname（worker_id 的前缀部分）。
     * 用于 worker_registry 按 hostname 检索本机历史实例。
     */
    String currentHostname();
}
