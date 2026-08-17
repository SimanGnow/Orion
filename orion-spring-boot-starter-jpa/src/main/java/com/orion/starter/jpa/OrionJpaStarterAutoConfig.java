package com.orion.starter.jpa;

import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.transport.EventTransport;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
import com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * P1-7: starter-jpa 的持久化事件链装配——从原 starter 的 {@code DomainEventAutoConfig} /
 * {@code EventHandlerConfig} 摘出所有<b>JPA/Outbox 绑定</b>的 bean。依赖的实现 bean 来自：
 * {@code ReceivedEventRepository}←orion-jpa；{@code OutboxEventService}/{@code WorkerIdGenerator}←orion-outbox-jpa；
 * {@code DurableEventPublisher} 是 U2 唯一事务内 Outbox 计划入口；其默认实现与依赖它的
 * batch/collector 位于后置的独立 auto-configuration，确保只有快照写入能力在场时才装配。
 * <p>{@code receiptAwareEventExecutor} 只观察由用户或前置 JPA 配置提供的 repository；依赖该
 * executor 的 broker invoker 位于独立后置配置，避免同类 bean-presence 条件的注册顺序风险。</p>
 */
@AutoConfiguration(after = OrionAutoConfig.class,
        afterName = "com.orion.jpa.config.OrionJpaAutoConfig")
public class OrionJpaStarterAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ReceivedEventRepository.class)
    @ConditionalOnSingleCandidate(ReceivedEventRepository.class)
    public ReceiptAwareEventExecutor receiptAwareEventExecutor(
            ReceivedEventRepository receivedEventRepository) {
        return new TransactionalReceiptAwareEventExecutor(receivedEventRepository);
    }

    @Bean
    @ConditionalOnMissingBean(DeliveryPlanner.class)
    public DeliveryPlanner deliveryPlanner(
            ObjectProvider<EventTransport> distributedPublishers,
            @Qualifier(OrionJpaStarterLocalFirstCapabilityAutoConfig.CAPABILITY_BEAN_NAME)
            ObjectProvider<LocalFirstDeliveryCapability> localFirstCapabilities) {
        EventTransport distributedPublisher = resolveSingleDistributedPublisher(
                distributedPublishers, "delivery planning");
        String transportTarget = distributedPublisher == null ? null : distributedPublisher.transportTarget();
        if (transportTarget != null && transportTarget.isBlank()) {
            throw new IllegalStateException("EventTransport.transportTarget() must not be blank");
        }
        LocalFirstDeliveryCapability localFirstCapability = localFirstCapabilities.getIfAvailable(
                () -> LocalFirstDeliveryCapability.disabled(
                        "canonical LOCAL_FIRST capability bean is unavailable"));
        return new DefaultDeliveryPlanner(transportTarget, localFirstCapability);
    }

    @Bean
    @ConditionalOnMissingBean(TransactionCommittedEventPublisher.class)
    public TransactionCommittedEventPublisher transactionCommittedEventPublisher(
            ApplicationEventPublisher applicationEventPublisher) {
        return new DefaultTransactionCommittedEventPublisher(applicationEventPublisher);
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
