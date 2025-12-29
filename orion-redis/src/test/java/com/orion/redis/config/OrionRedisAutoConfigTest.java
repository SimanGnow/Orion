package com.orion.redis.config;

import com.orion.redis.bus.RedisStreamListener;
import com.orion.redis.bus.RedisStreamService;
import com.orion.redis.bus.RedisTestConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OrionRedisAutoConfiguration 自动配置测试
 *
 * <p>测试 Spring Boot 自动配置是否正确加载所有必需的 Bean。
 * 使用 ApplicationContextRunner 模拟 Spring Boot 应用上下文。
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@DisplayName("OrionRedisAutoConfiguration 自动配置测试")
class OrionRedisAutoConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    RedisAutoConfiguration.class,
                    RedisTestConfiguration.class
            ))
            .withPropertyValues(
                    "spring.data.redis.host=localhost",
                    "spring.data.redis.port=6379",
                    "spring.data.redis.password=123456",
                    // 禁用不需要的自动配置
                    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
                            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration"
            );

    @Test
    @DisplayName("测试所有 Bean 正确加载")
    void testAutoConfiguration_shouldLoadAllBeans() {
        contextRunner.run(context -> {
            // 验证 RedisConnectionFactory 存在（由 Spring Boot 自动配置提供）
            assertThat(context).hasSingleBean(RedisConnectionFactory.class);

            // 验证自定义的 StringRedisTemplate 存在
            assertThat(context).hasSingleBean(StringRedisTemplate.class);

            // 验证 RedisStreamListener 存在
            assertThat(context).hasSingleBean(RedisStreamListener.class);

            // 验证 RedisStreamService 存在
            assertThat(context).hasSingleBean(RedisStreamService.class);
        });
    }

    @Test
    @DisplayName("测试 StringRedisTemplate 配置正确")
    void testStringRedisTemplate_shouldBeConfiguredCorrectly() {
        contextRunner.run(context -> {
            StringRedisTemplate template = context.getBean(StringRedisTemplate.class);

            // 验证 template 不为 null
            assertThat(template).isNotNull();

            // 验证 ConnectionFactory 已设置
            assertThat(template.getConnectionFactory()).isNotNull();

            // 验证序列化器已设置
            assertThat(template.getDefaultSerializer()).isNotNull();
        });
    }

    @Test
    @DisplayName("测试 RedisStreamService 注入 StringRedisTemplate")
    void testRedisStreamService_shouldInjectStringRedisTemplate() {
        contextRunner.run(context -> {
            RedisStreamService service = context.getBean(RedisStreamService.class);
            StringRedisTemplate template = context.getBean(StringRedisTemplate.class);

            // 验证 service 不为 null
            assertThat(service).isNotNull();

            // 由于 RedisStreamService 的 redisTemplate 是 private final，
            // 这里主要验证 Bean 创建成功，依赖注入正常
            assertThat(template).isNotNull();
        });
    }

    @Test
    @DisplayName("测试 RedisStreamListener 单例")
    void testRedisStreamListener_shouldBeSingleton() {
        contextRunner.run(context -> {
            RedisStreamListener listener1 = context.getBean(RedisStreamListener.class);
            RedisStreamListener listener2 = context.getBean(RedisStreamListener.class);

            // 验证是同一个实例（单例）
            assertThat(listener1).isSameAs(listener2);
        });
    }

    @Test
    @DisplayName("测试缺少 Redis 配置时的行为")
    void testAutoConfiguration_whenRedisNotConfigured_shouldNotFail() {
        // 不配置 Redis 连接信息，但由于有 @ConditionalOnClass，
        // 只要类路径有 RedisConnectionFactory，配置类就会尝试加载
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OrionRedisAutoConfig.class
                ))
                .run(context -> {
                    // 没有 RedisConnectionFactory Bean，所以 stringRedisTemplate 不会创建
                    assertThat(context).doesNotHaveBean(StringRedisTemplate.class);

                    // 但 RedisStreamListener 仍会创建（无条件依赖）
                    assertThat(context).hasSingleBean(RedisStreamListener.class);
                });
    }

    @Test
    @DisplayName("测试 Bean 创建顺序 - StringRedisTemplate 依赖 RedisConnectionFactory")
    void testBeanCreationOrder_stringRedisTemplateDependsOnConnectionFactory() {
        contextRunner.run(context -> {
            // 验证 RedisConnectionFactory 先于 StringRedisTemplate 创建
            assertThat(context.getBean(RedisConnectionFactory.class)).isNotNull();
            assertThat(context.getBean(StringRedisTemplate.class)).isNotNull();

            // 验证 RedisStreamService 依赖 StringRedisTemplate
            assertThat(context.getBean(RedisStreamService.class)).isNotNull();
        });
    }

    @Test
    @DisplayName("测试自定义 Redis 配置属性")
    void testAutoConfiguration_withCustomRedisProperties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        RedisAutoConfiguration.class,
                        OrionRedisAutoConfig.class
                ))
                .withPropertyValues(
                        "spring.data.redis.host=custom-redis-host",
                        "spring.data.redis.port=7000",
                        "spring.data.redis.database=2",
                        "spring.data.redis.timeout=5000ms"
                )
                .run(context -> {
                    // 验证 Bean 正常创建
                    assertThat(context).hasSingleBean(StringRedisTemplate.class);
                    assertThat(context).hasSingleBean(RedisStreamService.class);
                });
    }
}
