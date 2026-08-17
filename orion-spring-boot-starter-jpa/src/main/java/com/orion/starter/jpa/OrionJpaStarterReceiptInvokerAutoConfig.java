package com.orion.starter.jpa;

import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;

/** Receipt executor 装配完成后再判定并创建 broker handler invoker。 */
@AutoConfiguration(after = OrionJpaStarterAutoConfig.class)
@ConditionalOnBean(ReceivedEventRepository.class)
public class OrionJpaStarterReceiptInvokerAutoConfig {

    /**
     * P2-7 / 2.1-K1 review / 2.1-K3 followup#2：consumer_id 解析顺序 {@code orion.event.consumer-id}
     * → {@code orion.kafka.consumer-group} → {@code spring.kafka.consumer.group-id}
     * → {@code orion.redis.stream.consumer-group} → {@code spring.application.name} → {@code __default__}。
     *
     * <p>broker 配置只提供 identity，不改变 receipt executor 的事务和持久化边界。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnSingleCandidate(ReceiptAwareEventExecutor.class)
    public ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
            ReceiptAwareEventExecutor receiptAwareEventExecutor,
            EventHandlerRegistry eventHandlerRegistry,
            @Value("${orion.event.consumer-id:${orion.kafka.consumer-group:${spring.kafka.consumer.group-id:${orion.redis.stream.consumer-group:${spring.application.name:__default__}}}}}") String consumerId) {
        return new ReceivedEventHandlerInvoker(
                receiptAwareEventExecutor, eventHandlerRegistry, consumerId);
    }
}
