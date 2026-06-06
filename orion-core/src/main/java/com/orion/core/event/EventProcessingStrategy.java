package com.orion.core.event;

/**
 * @deprecated 已迁至 {@link com.orion.event.core.EventProcessingStrategy}（P1-9 Step 3）。
 * 兼容旧 import 的转发壳——继承新接口。请更新 import 到 {@code com.orion.event.core}。
 * 下一大版本删除。
 */
@Deprecated
public interface EventProcessingStrategy extends com.orion.event.core.EventProcessingStrategy {
}
