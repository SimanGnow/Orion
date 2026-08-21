package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.util.ClassUtils;

/**
 * Kafka 集成事件总线自动配置（2.1-K2 发布路径装配；2.1-K5 补全条件装配 + 双 starter 守卫）。
 *
 * <p>仅装配发布侧 bean（{@link KafkaEventBus} + 自持 {@link GsonEventJsonCodec} + {@link KafkaEventBusProperties}）。
 * 消费侧由 {@link KafkaConsumerAutoConfig}（类级 {@code @ConditionalOnBean(IntegrationEventConsumer)}，需 starter-jpa）；
 * topic 自动创建由 {@link KafkaTopicAdminAutoConfig}（不挂 consumer 门控）。三者经
 * {@code META-INF/spring/...AutoConfiguration.imports} 自动注册（K4 followup#2）。
 *
 * <p><b>双 broker fail-fast 守卫（2.1-K5，ADR-0005 §2.5）</b>：{@link #kafkaBrokerExclusivityGuard()} bean
 * 实例化时检测 {@code com.orion.eventbus.redis.RedisEventBus} 在场即 throw {@link IllegalStateException}--双 broker
 * 默认二选一，并存非法（非静默二选一、非依赖两 candidate 出现）。{@code starter-all} 聚合壳传递含 {@code starter-redis}，
 * 故 {@code starter-all + starter-kafka} 同样拦截。守卫<b>不带类级 {@code @ConditionalOnProperty}</b>--starter-kafka
 * 在场即跑，避免属性未设时漏检双 starter。不引入 {@code orion.eventbus.broker} 属性：并存仲裁若需，单列后续 ADR
 * 引入（届时 redis 侧同步加 {@code @ConditionalOnProperty}，属破坏性变更）。
 *
 * <p><b>实现选型</b>：用 {@code @Bean} 实例期 throw（非 {@code @PostConstruct}）--后者在经 {@code AutoConfigurations.of()}
 * 注册的 auto-config 上不触发（ApplicationContextRunner 实测），而 bean 实例化（非 lazy singleton 在 refresh 期
 * {@code finishBeanFactoryInitialization} 全量创建）可靠 fire，真容器与测试一致。
 *
 * <p><b>抢先 NoOp fallback</b>：类级 {@code @AutoConfigureBefore(name=OrionAutoConfig)} 使本模块的
 * {@link KafkaEventBus}（{@code @ConditionalOnMissingBean(IntegrationEventBus)}）先于 starter-core 的
 * {@code NoOpIntegrationEventBus} fallback 注册（守卫已保证 redis 不在场，唯一竞争者为 NoOp，无竞态）。
 * 用 name 形式免对 starter-core 反向编译依赖（同 redis 口径）。
 *
 * <p>{@link KafkaEventBus} 用 {@code ObjectProvider<TopicResolver>} 惰性兜底（不在本 auto-config 注册 fallback
 * resolver bean，避免 {@code @AutoConfigureBefore} 抢先 starter-core 装饰 resolver，镜像 redis）。
 */
@AutoConfiguration
@AutoConfigureBefore(name = "com.orion.starter.autoconfigure.OrionAutoConfig")
@EnableConfigurationProperties(KafkaEventBusProperties.class)
public class OrionEventBusKafkaAutoConfig {

    /** Redis 总线 FQCN--在场即或ion-event-bus-redis（= starter-redis / starter-all）在场。 */
    private static final String REDIS_EVENT_BUS_CLASS = "com.orion.eventbus.redis.RedisEventBus";

    /**
     * 双 broker fail-fast 守卫（ADR-0005 §2.5）：classpath 同时存在 redis 总线即拒绝启动。
     * <p>bean 实例化期（非 lazy singleton，refresh 全量创建）throw {@link IllegalStateException}，真容器与
     * ApplicationContextRunner 一致 fire。返回无状态哨兵 bean（无依赖、无副作用）。
     */
    @Bean
    KafkaBrokerExclusivityGuard kafkaBrokerExclusivityGuard() {
        // Use the context loader so isolated ApplicationContextRunner/classloader setups observe the same
        // broker classpath as Spring. A null context loader is possible in embedded launchers; fall back to
        // the auto-config loader for the normal application classpath check.
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        if (contextClassLoader == null) {
            contextClassLoader = getClass().getClassLoader();
        }
        if (ClassUtils.isPresent(REDIS_EVENT_BUS_CLASS, contextClassLoader)) {
            throw new IllegalStateException(
                    "检测到 classpath 同时存在 orion-event-bus-redis（RedisEventBus）与 orion-event-bus-kafka"
                            + "--Orion 双 broker 默认二选一，并存非法（ADR-0005 §2.5）。"
                            + "请移除其一：业务用 Kafka 则仅留 orion-spring-boot-starter-kafka"
                            + "（并移除 starter-redis / starter-all 聚合壳，后者传递含 starter-redis）；"
                            + "用 Redis 则仅留 starter-redis / starter-all。"
                            + "并存仲裁（property-gated coexistence）若需，单列后续 ADR 引入。");
        }
        return KafkaBrokerExclusivityGuard.INSTANCE;
    }

    /**
     * 事件 JSON codec（Kafka adapter 自持 Gson，ADR-0005 §2.3）。注入 P2-5 升级器工厂 + P2-4 类型注册表
     * （均可选，纯 kafka 上下文无 starter-core 装配时按无升级处理）。
     */
    @Bean
    @ConditionalOnMissingBean
    public EventJsonCodec eventJsonCodec(ObjectProvider<EventUpgraderFactory> upgraderFactory,
                                         ObjectProvider<EventTypeRegistry> registry) {
        return new GsonEventJsonCodec(upgraderFactory.getIfAvailable(), registry.getIfAvailable());
    }

    /**
     * Kafka 集成事件发布器。{@code @ConditionalOnMissingBean(IntegrationEventBus.class)} 让位业务自定义总线；
     * 类级 {@code @AutoConfigureBefore(OrionAutoConfig)} 抢先 starter-core 的 {@code NoOpIntegrationEventBus}
     * 兜底（双 starter 守卫保证 redis 不在场，唯一竞争者为 NoOp，无竞态）。
     */
    @Bean
    @ConditionalOnMissingBean(KafkaEventBus.class)
    public KafkaEventBus kafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
                                       KafkaEventBusProperties properties,
                                       EventJsonCodec codec) {
        return new KafkaEventBus(kafkaTemplate, properties, codec);
    }
}
