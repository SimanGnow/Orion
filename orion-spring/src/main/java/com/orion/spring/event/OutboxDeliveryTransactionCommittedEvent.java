package com.orion.spring.event;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import org.springframework.context.ApplicationEvent;

import java.util.List;
import java.util.Objects;

/**
 * 持久化 Outbox 投递的事务绑定信号。
 *
 * <p>事件有意只携带键。AFTER_COMMIT 处理必须重新加载持久化快照，使正常路径和补偿路径共享唯一持久化事实来源。</p>
 */
public final class OutboxDeliveryTransactionCommittedEvent extends ApplicationEvent {

    private final List<OutboxDeliveryKey> keys;

    public OutboxDeliveryTransactionCommittedEvent(Object source, List<OutboxDeliveryKey> keys) {
        super(Objects.requireNonNull(source, "source must not be null"));
        this.keys = List.copyOf(Objects.requireNonNull(keys, "keys must not be null"));
    }

    public List<OutboxDeliveryKey> getKeys() {
        return keys;
    }
}
