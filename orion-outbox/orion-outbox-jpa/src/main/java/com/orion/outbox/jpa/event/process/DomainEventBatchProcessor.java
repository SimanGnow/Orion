package com.orion.outbox.jpa.event.process;

import com.orion.api.event.data.EventData;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 将收集到的领域事件聚合到中性的持久化发布路径。
 *
 * <p>本适配器既不拥有事务，也不创建 JPA Outbox 实体。调用方事务由
 * {@link DurableEventPublisher} 独占完成校验、规划和追加。</p>
 */
@Slf4j
public class DomainEventBatchProcessor implements DomainEventBatchPublisher {

    private final DurableEventPublisher durableEventPublisher;

    public DomainEventBatchProcessor(DurableEventPublisher durableEventPublisher) {
        this.durableEventPublisher = Objects.requireNonNull(
                durableEventPublisher, "durableEventPublisher must not be null");
    }

    /**
     * 将收集到的 core 事件转换为中性快照，并将完整批次委托给持久化入口。
     *
     * @param envelopes 在调用方事务中收集的聚合事件封装
     */
    @Override
    public void persistAndPublish(List<DomainEventEnvelope> envelopes) {
        if (CollectionUtils.isEmpty(envelopes)) {
            return;
        }

        List<EventData<? extends com.orion.api.event.DomainEvent>> events = new ArrayList<>();
        for (DomainEventEnvelope envelope : envelopes) {
            for (DomainEvent event : envelope.events()) {
                events.add(DomainEventDataSnapshot.from(event));
            }
        }
        if (events.isEmpty()) {
            return;
        }

        log.debug("Planning {} aggregate events from {} envelopes", events.size(), envelopes.size());
        durableEventPublisher.publishAll(this, List.copyOf(events));
    }
}
