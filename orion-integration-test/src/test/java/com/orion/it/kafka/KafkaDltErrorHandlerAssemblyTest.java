package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 review followup#2：Boot {@link KafkaAutoConfiguration} 组合下 error handler 装配测试。
 *
 * <p>验证 {@code kafkaErrorHandler}（{@code @ConditionalOnProperty orion.kafka.dlt-enabled}，<b>非</b>
 * {@code @ConditionalOnBean(KafkaTemplate)}）在 Boot KafkaAutoConfiguration 在场时不因 auto-config 排序被静默跳过：
 * dlt-enabled=true（默认）-> {@link DefaultErrorHandler} 装配；dlt-enabled=false -> 无 error handler bean。
 * 空 topic provider（0 容器）确保 SmartLifecycle 启动不触 broker，纯装配断言（同 {@code KafkaConsumerStarterAssemblyTest}）。
 *
 * <p>review followup#2 根因消除：error handler 自建 DLT producer（不依赖外部 KafkaTemplate bean），故无 KafkaTemplate
 * 排序时序；本测试用 {@link AutoConfigurations#of}（与生产 imports 同排序规则）+ Boot KafkaAutoConfiguration 复现生产组合，
 * 断言 error handler 不被跳过。
 */
@DisplayName("2.1-K4 followup#2：Boot KafkaAutoConfiguration 组合下 error handler 装配")
class KafkaDltErrorHandlerAssemblyTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    KafkaAutoConfiguration.class, KafkaConsumerAutoConfig.class))
            // 2.1-K5：不导入 OrionEventBusKafkaAutoConfig--其 @Bean 双 broker 守卫在本模块（redis 在 test
            // classpath）会 fail-fast。本测试聚焦 error handler 装配（在 KafkaConsumerAutoConfig），自带 codec
            // bean，不依赖 publisher auto-config。全 kafka 三 config + Boot 组合由 starter-kafka 模块的
            // StarterKafkaCoreCompositionTest / StarterKafkaBootIT（redis-free）覆盖。
            .withBean(EventJsonCodec.class, GsonEventJsonCodec::new)
            .withBean(IntegrationEventTopicProvider.class, () -> Set::of)
            .withBean(IntegrationEventConsumer.class, () -> (IntegrationEventConsumer) eventData -> { });

    @Test
    @DisplayName("dlt-enabled=true（默认）-> DefaultErrorHandler 装配（Boot KafkaAutoConfiguration 在场不跳过）")
    void errorHandlerAssemblesUnderBootKafkaAutoConfiguration() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CommonErrorHandler.class);
            assertThat(context.getBean(CommonErrorHandler.class)).isInstanceOf(DefaultErrorHandler.class);
        });
    }

    @Test
    @DisplayName("dlt-enabled=false -> 无 error handler bean（回退 Spring Kafka 隐式默认）")
    void errorHandlerAbsentWhenDltDisabled() {
        runner.withPropertyValues("orion.kafka.dlt-enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(CommonErrorHandler.class);
        });
    }

    @Test
    @DisplayName("review followup#3#1：DLT holder 不污染 Boot 主 KafkaTemplate/ProducerFactory（无 @ConditionalOnMissingBean 退让）")
    void dltHolderDoesNotPolluteBootMainProducerChain() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            // Boot 主 kafkaTemplate / kafkaProducerFactory 仍装配（未被 DLT bean 退让）
            assertThat(context).hasBean("kafkaTemplate");
            assertThat(context).hasBean("kafkaProducerFactory");
            // 主 KafkaTemplate / ProducerFactory 各单 bean（DLT holder 是自定义类型，不暴露这两个类型）
            assertThat(context).hasSingleBean(KafkaTemplate.class);
            assertThat(context).hasSingleBean(ProducerFactory.class);
            // DLT holder 独立装配
            assertThat(context).hasBean("orionDltProducerHolder");
        });
    }
}
