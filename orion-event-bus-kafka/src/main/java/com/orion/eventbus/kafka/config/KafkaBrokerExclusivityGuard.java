package com.orion.eventbus.kafka.config;

/**
 * 双 broker 排他性守卫哨兵 bean（2.1-K5，ADR-0005 §2.5）。
 *
 * <p>无状态、无依赖标记 bean。{@link OrionEventBusKafkaAutoConfig#kafkaBrokerExclusivityGuard()} 实例化期
 * 检测 redis 总线在场即 throw {@link IllegalStateException}（fail-fast）；通过检测后返回本哨兵，占位使守卫 bean
 * 正常装配。无外部消费方--仅用作「实例化期 throw」的载体（非 lazy singleton 在 refresh 期全量创建，可靠 fire）。
 */
public final class KafkaBrokerExclusivityGuard {

    static final KafkaBrokerExclusivityGuard INSTANCE = new KafkaBrokerExclusivityGuard();

    private KafkaBrokerExclusivityGuard() {
    }
}
