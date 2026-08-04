package com.orion.starter.jpa;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * U2 aggregate 事件收集链的后置装配。
 *
 * <p>单独判断 durable publisher，以便用户提供兼容的自定义 publisher 时仍可复用 batch/collector，
 * 也避免无快照能力的应用出现只收集、不持久化的半链路。</p>
 */
@AutoConfiguration(after = OrionJpaStarterDurablePublisherAutoConfig.class)
@ConditionalOnBean(DurableEventPublisher.class)
public class OrionJpaStarterDomainEventAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    public DomainEventBatchProcessor domainEventBatchProcessor(DurableEventPublisher durableEventPublisher) {
        return new DomainEventBatchProcessor(durableEventPublisher);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventCollector domainEventCollector(
            DomainEventBatchPublisher batchPublisher,
            InTransactionProjectionDispatcher inTransactionDispatcher) {
        return new DefaultDomainEventCollector(batchPublisher, inTransactionDispatcher);
    }
}
