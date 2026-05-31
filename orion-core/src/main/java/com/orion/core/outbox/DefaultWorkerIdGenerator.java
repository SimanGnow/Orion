package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.UUID;

/**
 * {@link WorkerIdGenerator} 默认实现：构造时一次性生成 {@code ${HOSTNAME}#${UUID}}，
 * 同一实例内多次调用返回同一值。
 * <p>
 * 主机名解析顺序：
 * <ol>
 *   <li>{@link InetAddress#getLocalHost()} 获取本机主机名</li>
 *   <li>环境变量 {@code HOSTNAME}（容器场景常用）</li>
 *   <li>fallback 字面量 {@code "unknown-host"}</li>
 * </ol>
 */
@Deprecated
public final class DefaultWorkerIdGenerator implements WorkerIdGenerator {

    private final String hostname;
    private final String workerId;

    public DefaultWorkerIdGenerator() {
        this.hostname = resolveHostname();
        this.workerId = hostname + "#" + UUID.randomUUID();
    }

    @Override
    public String currentWorkerId() {
        return workerId;
    }

    @Override
    public String currentHostname() {
        return hostname;
    }

    private static String resolveHostname() {
        try {
            String name = InetAddress.getLocalHost().getHostName();
            if (name != null && !name.isBlank()) {
                return name;
            }
        } catch (UnknownHostException ignored) {
            // 落入下一级 fallback
        }
        String envHost = System.getenv("HOSTNAME");
        if (envHost != null && !envHost.isBlank()) {
            return envHost;
        }
        return "unknown-host";
    }
}
