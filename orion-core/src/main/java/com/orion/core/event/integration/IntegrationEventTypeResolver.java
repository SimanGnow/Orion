package com.orion.core.event.integration;

/**
 * @deprecated 已迁至 {@link com.orion.event.core.integration.IntegrationEventTypeResolver}（P1-9 Step 3）。
 * 兼容旧 import 的转发壳——继承新接口；重写 {@link #resolveType(String)} 以协变缩小返回类型到旧 core
 * {@link IntegrationEvent}（{@code core.IntegrationEvent implements api.IntegrationEvent}，是合法的协变缩窄），
 * 旧业务方按 {@code Class<? extends core.IntegrationEvent>} 接收返回值仍可编译。
 * 请更新 import 到 {@code com.orion.event.core.integration}。下一大版本删除。
 */
@Deprecated
public interface IntegrationEventTypeResolver extends com.orion.event.core.integration.IntegrationEventTypeResolver {

    @Override
    Class<? extends IntegrationEvent> resolveType(String topic);
}
