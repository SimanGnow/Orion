package com.orion.it.kafka;

import com.orion.core.event.integration.IntegrationEventConversionManager;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.bus.EventBus;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaConsumerEndpointRegistrar;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.ConsumerFactory;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 2.1-K3 review followup #2：真实 starter 组合装配测试（K5 imports 注册前置回归）。
 *
 * <p>{@code KafkaConsumerAutoConfig} 类级 {@code @ConditionalOnBean(IntegrationEventConsumer)} 只能看到
 * 「已处理」的 bean 定义；生产 invoker 定义在 starter-jpa {@code OrionJpaStarterAutoConfig}。
 * {@link AutoConfigurations#of} 采用与生产 imports 相同的排序规则（FQCN 字母序 + before/after 约束），
 * {@code com.orion.eventbus.kafka...} 字母序先于 {@code com.orion.starter.jpa...}——无 {@code afterName}
 * 约束时条件过早求值，应用正常启动但消费翼整体静默跳过。既有 {@code KafkaConsumerManualAckIT} 用
 * 用户级 {@code @Bean} 提供 consumer（先于全部 auto-config 注册），掩盖了该时序，故本测试不提供任何
 * 用户级 {@code IntegrationEventConsumer}。
 *
 * <p>空 topic provider（0 容器）确保 SmartLifecycle 启动不触 broker，纯装配断言。
 */
@DisplayName("2.1-K3 followup#2：Kafka 消费翼 × starter-jpa 真实组合装配")
class KafkaConsumerStarterAssemblyTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionJpaStarterAutoConfig.class, KafkaConsumerAutoConfig.class))
            // starter-jpa outbox 链依赖的实现 bean（mock 替身，构造期不触库）——同 StarterJpaAutoConfigurationTest
            .withBean(OutboxEventRepository.class, () -> mock(OutboxEventRepository.class))
            .withBean(OutboxEventFactory.class, () -> mock(OutboxEventFactory.class))
            .withBean(IntegrationEventConversionManager.class, () -> mock(IntegrationEventConversionManager.class))
            .withBean(OutboxEventService.class, () -> mock(OutboxEventService.class))
            .withBean(WorkerIdGenerator.class, () -> mock(WorkerIdGenerator.class))
            .withBean(EventBus.class, () -> mock(EventBus.class))
            // C2: InTransactionProjectionDispatcher 由 CoreEventConfig（starter-core）装配；
            // 生产 starter-jpa+starter-core 同时加载，本隔离测试补 dispatcher bean 以还原生产组合。
            .withBean(InTransactionProjectionDispatcher.class, InTransactionProjectionDispatcher::new)
            // invoker 装配门槛：ReceivedEventRepository 在场（invoker 即消费翼所需 IntegrationEventConsumer）
            .withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
            // kafka 消费翼依赖：codec + 空 topic provider
            .withBean(EventJsonCodec.class, GsonEventJsonCodec::new)
            .withBean(IntegrationEventTopicProvider.class, () -> Set::of);

    @Test
    @DisplayName("invoker 来自 starter-jpa 时消费翼完整装配（无用户级 consumer bean）")
    void consumerWingAssemblesWhenInvokerComesFromJpaStarter() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IntegrationEventHandlerInvoker.class);
            assertThat(context).hasSingleBean(KafkaIntegrationEventListener.class);
            assertThat(context).hasSingleBean(KafkaConsumerEndpointRegistrar.class);
        });
    }

    @Test
    @DisplayName("仅配 spring.kafka.consumer.group-id 时实际 group 与幂等 consumer_id 身份一致")
    void kafkaGroupAndIdempotencyConsumerIdShareIdentityUnderStandardSpringConfig() {
        runner.withPropertyValues("spring.kafka.consumer.group-id=std-group").run(context -> {
            assertThat(context).hasNotFailed();
            ConsumerFactory<?, ?> factory =
                    context.getBean("orionKafkaConsumerFactory", ConsumerFactory.class);
            assertThat(factory.getConfigurationProperties())
                    .containsEntry(ConsumerConfig.GROUP_ID_CONFIG, "std-group");
            assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                    .isEqualTo("std-group");
        });
    }
}
