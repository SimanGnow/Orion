package com.orion.core.event.integration;

/**
 * @deprecated 已迁至 {@link com.orion.event.core.integration.IntegrationEventConsumer}（P1-9 Step 3）。
 * 兼容旧 import 的转发壳——继承新接口（functional interface 行为透传）；新接口使用
 * {@code com.orion.api.event.data.IntegrationEventData}（api 纯契约）替代旧
 * {@code com.orion.core.event.data.IntegrationEventData}（自身已 @Deprecated）。
 * 请更新 import 到 {@code com.orion.event.core.integration}。下一大版本删除。
 */
@Deprecated
@FunctionalInterface
public interface IntegrationEventConsumer extends com.orion.event.core.integration.IntegrationEventConsumer {
}
