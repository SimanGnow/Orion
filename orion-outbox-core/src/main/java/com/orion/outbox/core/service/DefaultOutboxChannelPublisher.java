package com.orion.outbox.core.service;

import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import com.orion.outbox.core.port.OutboxChannelPublisher;

import java.util.Objects;

/**
 * 派发一条不可变 Outbox 快照，不重新计算其路由。
 */
public final class DefaultOutboxChannelPublisher implements OutboxChannelPublisher {

    private final EventDispatcher eventDispatcher;
    private final EventTransport distributedPublisher;
    private final ReceiptAwareEventExecutor receiptExecutor;

    /**
     * @param distributedPublisher 唯一活动的中性 broker publisher；仅使用 LOCAL 的应用可为空
     */
    public DefaultOutboxChannelPublisher(
            EventDispatcher eventDispatcher,
            EventTransport distributedPublisher) {
        this(eventDispatcher, distributedPublisher, null);
    }

    public DefaultOutboxChannelPublisher(
            EventDispatcher eventDispatcher,
            EventTransport distributedPublisher,
            ReceiptAwareEventExecutor receiptExecutor) {
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher must not be null");
        this.distributedPublisher = distributedPublisher;
        this.receiptExecutor = receiptExecutor;
    }

    /** 返回只用于 LOCAL_FIRST 拓扑一致性比较的不透明本地 dispatcher 身份。 */
    public Object localDispatcherIdentity() {
        return eventDispatcher;
    }

    /** 返回只用于 LOCAL_FIRST 拓扑一致性比较的不透明 broker publisher 身份。 */
    public Object distributedPublisherIdentity() {
        return distributedPublisher;
    }

    /** 返回只用于 LOCAL_FIRST 拓扑一致性比较的不透明 receipt executor 身份。 */
    public Object receiptExecutorIdentity() {
        return receiptExecutor;
    }

    @Override
    public void publish(OutboxDelivery delivery) {
        if (delivery == null) {
            throw new IllegalArgumentException("delivery must not be null");
        }
        Channel channel = delivery.channel();
        if (channel == null) {
            throw new IllegalArgumentException("delivery.channel must not be null");
        }
        if (channel == Channel.LOCAL) {
            publishLocal(delivery);
            return;
        }
        if (channel == Channel.DISTRIBUTED) {
            if (distributedPublisher == null) {
                throw new IllegalStateException("No distributed broker publisher is configured");
            }
            distributedPublisher.send(delivery);
            return;
        }
        throw new IllegalArgumentException("Unsupported delivery channel: " + channel);
    }

    private void publishLocal(OutboxDelivery delivery) {
        DomainEventDataSnapshot<?> eventData = DomainEventDataSnapshot.from(delivery);
        String originConsumerId = delivery.originConsumerId();
        if (originConsumerId == null) {
            dispatchLocal(eventData);
            return;
        }
        if (originConsumerId.isBlank()) {
            throw new IllegalArgumentException("delivery.originConsumerId must not be blank");
        }
        if (receiptExecutor == null) {
            throw new IllegalStateException(
                    "ReceiptAwareEventExecutor is required for LOCAL_FIRST local delivery");
        }
        receiptExecutor.execute(
                eventData,
                originConsumerId,
                () -> dispatchLocal(eventData));
    }

    private void dispatchLocal(DomainEventDataSnapshot<?> eventData) {
        eventDispatcher.dispatch(com.orion.api.event.EventProcessingMode.SYNC, eventData);
    }
}
