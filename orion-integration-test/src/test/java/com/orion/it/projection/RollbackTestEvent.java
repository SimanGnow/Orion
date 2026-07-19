package com.orion.it.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.DomainEvent;

/** C2 回滚 IT 测试事件（LOCAL delivery，触发 IN_TRANSACTION 投影派发）。 */
@Published(delivery = Delivery.LOCAL)
public class RollbackTestEvent extends DomainEvent {
}
