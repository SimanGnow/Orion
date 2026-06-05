package com.orion.redis.config;

import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.lock.redis.config.OrionLockRedisAutoConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * @deprecated P1-6 起 {@code orion-redis} 已按职责拆为 {@code orion-event-bus-redis}（Redis Stream 总线）
 * + {@code orion-lock-redis}（Redisson 锁）。本类为兼容旧依赖路径的<b>聚合壳</b>：{@code @Import} 两个新
 * autoconfig 并在启动时打印一次 deprecation warning。请改依赖对应的新模块，下一大版本将删除 {@code orion-redis}。
 */
@Deprecated
@AutoConfiguration
@Import({OrionEventBusRedisAutoConfig.class, OrionLockRedisAutoConfig.class})
public class OrionRedisAutoConfig {

    private static final Logger log = LoggerFactory.getLogger(OrionRedisAutoConfig.class);

    public OrionRedisAutoConfig() {
        log.warn("orion-redis 已废弃（P1-6）：请改依赖 orion-event-bus-redis + orion-lock-redis；"
                + "当前经聚合壳 @Import 两个新 autoconfig 运行，下一大版本将删除 orion-redis。");
    }

    /**
     * P1-6 review followup [P1]：旧类型 {@link com.orion.redis.config.properties.RedisStreamProperties} 兼容 bean。
     * <p>新 autoconfig 仅以 {@code @Primary} 注册新类型 {@code com.orion.eventbus.redis.config.properties.RedisStreamProperties}；
     * 仍按旧类型 {@code com.orion.redis.config.properties.RedisStreamProperties} 注入的存量业务方需要一个该类型的 bean。
     * 本 bean 从新 primary bean 复制属性值（同一份 {@code orion.redis.stream.*} 配置）；旧类型注入命中本 bean，
     * 新类型注入命中新 primary bean，互不歧义。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public com.orion.redis.config.properties.RedisStreamProperties legacyRedisStreamProperties(
            com.orion.eventbus.redis.config.properties.RedisStreamProperties source) {
        com.orion.redis.config.properties.RedisStreamProperties legacy =
                new com.orion.redis.config.properties.RedisStreamProperties();
        BeanUtils.copyProperties(source, legacy);
        return legacy;
    }
}
