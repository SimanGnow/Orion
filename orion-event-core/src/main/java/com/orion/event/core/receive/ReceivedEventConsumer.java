package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;

/**
 * 中性 broker 接收消费者端口。
 */
@FunctionalInterface
public interface ReceivedEventConsumer {

    void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope);
}
