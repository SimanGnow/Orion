package com.orion.it.u2fixture;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

/**
 * U2 运行时守卫测试固定数据，特意放在应用扫描包之外。
 *
 * <p>它在结构上满足后续 U6 开闸的要求，但 U2 必须在持久化 writer I/O 前拒绝它。
 * 将它排除在 {@code com.orion.it.event} 之外，可以避免无关的 registry 升级测试把这个
 * 有意不可用的 LOCAL_FIRST 路由误判为自身的启动契约违规。</p>
 */
@Published(delivery = Delivery.LOCAL_FIRST, topic = "u2.e2e.local-first")
@RegisteredEvent(type = "u2.e2e.local-first", version = 1)
public final class U2DynamicLocalFirstEvent extends DomainEvent {
}
