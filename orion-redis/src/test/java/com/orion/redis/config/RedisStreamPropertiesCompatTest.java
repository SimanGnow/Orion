package com.orion.redis.config;

import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-6 review followup [P1] 回归：orion-redis 兼容壳必须为<b>旧类型</b>
 * {@link com.orion.redis.config.properties.RedisStreamProperties} 注册一个可注入的 bean，
 * 且不让按<b>新类型</b> {@link RedisStreamProperties} 注入产生歧义（新 bean {@code @Primary}）。
 *
 * <p>用轻量 {@code @Configuration} 还原「新 @Primary bean + 壳复制旧 bean」的装配（复用真实
 * {@link OrionRedisAutoConfig#legacyRedisStreamProperties} 拷贝逻辑），避免拉起需真 Redis 的 stream container。
 */
@DisplayName("orion-redis RedisStreamProperties 兼容 bean")
class RedisStreamPropertiesCompatTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CompatSetup.class);

    @Test
    @DisplayName("旧类型可注入（兼容壳 bean），新类型不歧义（@Primary 解析）")
    void oldTypeInjectableAndNewTypeUnambiguous() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();

            // 旧类型：仅兼容壳 bean 一个候选，可注入 + 配置值已复制
            assertThat(context).hasSingleBean(com.orion.redis.config.properties.RedisStreamProperties.class);
            com.orion.redis.config.properties.RedisStreamProperties legacy =
                    context.getBean(com.orion.redis.config.properties.RedisStreamProperties.class);
            assertThat(legacy.getConsumerGroup()).isEqualTo("svc-x");
            assertThat(legacy.getStreamKeyPrefix()).isEqualTo("k:");

            // 新类型：两个候选（新 + 旧 is-a 新）经 @Primary 解析，不抛 NoUniqueBeanDefinitionException
            RedisStreamProperties primary = context.getBean(RedisStreamProperties.class);
            assertThat(primary.getConsumerGroup()).isEqualTo("svc-x");
            assertThat(primary).isNotInstanceOf(com.orion.redis.config.properties.RedisStreamProperties.class);
        });
    }

    @Configuration
    static class CompatSetup {

        @Bean
        @Primary
        RedisStreamProperties redisStreamProperties() {
            RedisStreamProperties p = new RedisStreamProperties();
            p.setConsumerGroup("svc-x");
            p.setStreamKeyPrefix("k:");
            return p;
        }

        /** 复用真实壳工厂方法做属性复制，连带验证 copyProperties 行为。 */
        @Bean
        com.orion.redis.config.properties.RedisStreamProperties legacyRedisStreamProperties(RedisStreamProperties source) {
            return new OrionRedisAutoConfig().legacyRedisStreamProperties(source);
        }
    }
}
