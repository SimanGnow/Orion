package com.orion.eventbus.kafka.config;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.Map;

/**
 * DLT 死信 producer 生命周期 holder（2.1-K4 review followup#3#1）。
 *
 * <p>内部持 {@link DefaultKafkaProducerFactory} + {@link KafkaTemplate}，<b>不</b>将其暴露为公共 bean 类型。
 * 原 followup#2 暴露 {@code DefaultKafkaProducerFactory}/{@code KafkaTemplate} bean 会触发 Boot
 * {@code KafkaAutoConfiguration} 的 {@code @ConditionalOnMissingBean(ProducerFactory/KafkaTemplate)} 退让主链路 bean，
 * 致 {@code KafkaEventBus}（按类型注入 KafkaTemplate，无 qualifier）错用 DLT template--丢失 Boot customizer / converter /
 * 事务 / observation / connection-details 配置。本 holder 仅暴露自定义类型 {@link KafkaDltProducerHolder}，
 * Boot 主 {@code kafkaProducerFactory}/{@code kafkaTemplate} 不受影响。
 *
 * <p>{@link DisposableBean#destroy()} 关 producer factory -> context close 释放 producer 线程/连接（review followup#2#2 生命周期）。
 */
public class KafkaDltProducerHolder implements DisposableBean {

    private final DefaultKafkaProducerFactory<String, String> producerFactory;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public KafkaDltProducerHolder(Map<String, Object> producerConfig) {
        this.producerFactory = new DefaultKafkaProducerFactory<>(producerConfig);
        this.kafkaTemplate = new KafkaTemplate<>(producerFactory);
    }

    /** DLT recoverer 用的死信 producer template（内部实例，非 bean）。 */
    public KafkaTemplate<String, String> getKafkaTemplate() {
        return kafkaTemplate;
    }

    @Override
    public void destroy() {
        this.producerFactory.destroy();
    }
}
