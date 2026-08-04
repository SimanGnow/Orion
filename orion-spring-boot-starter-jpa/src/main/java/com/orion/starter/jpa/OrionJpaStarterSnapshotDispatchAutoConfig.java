package com.orion.starter.jpa;

import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.spring.event.EventPublisherListener;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * U2 persisted snapshot 的 AFTER_COMMIT 分发装配。
 *
 * <p>必须晚于 Outbox JPA 自动配置：{@link ConditionalOnBean} 需要观察已经注册的
 * Outbox 能力，不能在基础 starter 配置解析时过早求值，否则提交后 listener 会静默缺席。</p>
 */
@AutoConfiguration(after = OrionJpaStarterAutoConfig.class,
        afterName = "com.orion.outbox.jpa.config.OutboxJpaAutoConfig")
@ConditionalOnBean({OutboxEventService.class, WorkerIdGenerator.class,
        OutboxDeliveryReader.class, OutboxChannelPublisher.class})
public class OrionJpaStarterSnapshotDispatchAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    public EventPublisherListener eventPublisherListener(OutboxEventService outboxEventService,
                                                         WorkerIdGenerator workerIdGenerator,
                                                         OutboxDeliveryReader outboxDeliveryReader,
                                                         OutboxChannelPublisher outboxChannelPublisher) {
        return new EventPublisherListener(
                outboxEventService,
                workerIdGenerator,
                outboxDeliveryReader,
                outboxChannelPublisher);
    }
}
