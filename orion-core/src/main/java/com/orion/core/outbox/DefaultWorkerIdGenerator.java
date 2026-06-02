package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

/**
 * {@link WorkerIdGenerator} 向后兼容壳——委托到 {@link com.orion.outbox.core.port.DefaultWorkerIdGenerator}。
 * <p>
 * orion-outbox-core 摘 orion-core 后，内部装配统一使用 port 路径；
 * 本类仅保留给极少数仍 import 旧路径的外部代码编译通过。
 */
@Deprecated
public final class DefaultWorkerIdGenerator implements WorkerIdGenerator {

    private final com.orion.outbox.core.port.DefaultWorkerIdGenerator delegate =
            new com.orion.outbox.core.port.DefaultWorkerIdGenerator();

    @Override
    public String currentWorkerId() {
        return delegate.currentWorkerId();
    }

    @Override
    public String currentHostname() {
        return delegate.currentHostname();
    }
}
