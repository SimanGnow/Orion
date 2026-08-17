package com.orion.starter.jpa;

import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.transport.EventTransport;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.spring.event.DefaultDurableEventPublisher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * U2 durable publisher 的后置装配。
 *
 * <p>必须与基础 JPA starter 配置分离：{@link ConditionalOnBean} 只判断由用户或
 * {@code OutboxJpaAutoConfig} 提前定义的快照 writer，不能在同一 auto-configuration 内判断
 * 自己刚定义的 bean。缺少 {@link OutboxDeliveryWriter} 时整体退让，避免半装配的发布链。</p>
 */
@AutoConfiguration(after = {
        OrionJpaStarterAutoConfig.class,
        OrionJpaStarterLocalFirstCapabilityAutoConfig.class
},
        afterName = "com.orion.outbox.jpa.config.OutboxJpaAutoConfig")
@ConditionalOnBean(OutboxDeliveryWriter.class)
public class OrionJpaStarterDurablePublisherAutoConfig {

    @Bean
    @ConditionalOnMissingBean(DurableEventPublisher.class)
    public DurableEventPublisher durableEventPublisher(
            DeliveryPlanner deliveryPlanner,
            OutboxDeliveryWriter outboxDeliveryWriter,
            TransactionCommittedEventPublisher transactionCommittedEventPublisher,
            ObjectProvider<EventTransport> distributedPublishers,
            @Qualifier(OrionJpaStarterLocalFirstCapabilityAutoConfig.CAPABILITY_BEAN_NAME)
            ObjectProvider<LocalFirstDeliveryCapability> localFirstCapabilities) {
        boolean distributedDeliveryEnabled = resolveSingleDistributedPublisher(
                distributedPublishers, "durable publishing") != null;
        LocalFirstDeliveryCapability localFirstCapability = localFirstCapabilities.getIfAvailable(
                () -> LocalFirstDeliveryCapability.disabled(
                        "canonical LOCAL_FIRST capability bean is unavailable"));
        return new DefaultDurableEventPublisher(
                deliveryPlanner,
                outboxDeliveryWriter,
                transactionCommittedEventPublisher,
                distributedDeliveryEnabled,
                localFirstCapability);
    }

    private static EventTransport resolveSingleDistributedPublisher(
            ObjectProvider<EventTransport> distributedPublishers,
            String usage) {
        List<EventTransport> candidates = distributedPublishers.orderedStream().toList();
        if (candidates.size() > 1) {
            throw new IllegalStateException(
                    "At most one EventTransport may be active for U2 " + usage + "; found "
                            + candidates.size());
        }
        return candidates.isEmpty() ? null : candidates.getFirst();
    }
}
