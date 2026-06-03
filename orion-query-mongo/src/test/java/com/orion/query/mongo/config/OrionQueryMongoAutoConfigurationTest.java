package com.orion.query.mongo.config;

import com.mongodb.client.MongoClients;
import com.orion.query.mongo.MongoQueryExecutor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OrionQueryMongoAutoConfiguration} 自动配置测试。
 *
 * <p>重点验证 {@code @ConditionalOnBean(MongoTemplate.class)} 的注册顺序：本自动配置必须在
 * Boot 的 {@link MongoDataAutoConfiguration} 之后评估，否则 {@code MongoTemplate} 尚未注册，
 * {@link MongoQueryExecutor} 会被静默漏掉。用真 Boot Mongo 自动配置复现该链路（不连库，bean 惰性创建）。
 */
@DisplayName("OrionQueryMongoAutoConfiguration 自动配置测试")
class OrionQueryMongoAutoConfigurationTest {

    @Test
    @DisplayName("Boot 默认创建 MongoTemplate 后自动注册 MongoQueryExecutor")
    void registersExecutorAfterBootMongoTemplate() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        MongoAutoConfiguration.class,
                        MongoDataAutoConfiguration.class,
                        OrionQueryMongoAutoConfiguration.class))
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(MongoTemplate.class)
                        .hasSingleBean(MongoQueryExecutor.class));
    }

    @Test
    @DisplayName("上下文无 MongoTemplate 时不注册 MongoQueryExecutor")
    void backsOffWhenNoMongoTemplate() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrionQueryMongoAutoConfiguration.class))
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(MongoQueryExecutor.class));
    }

    @Test
    @DisplayName("已存在自定义 MongoQueryExecutor 时 @ConditionalOnMissingBean 退让")
    void backsOffWhenUserDefinesExecutor() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        MongoAutoConfiguration.class,
                        MongoDataAutoConfiguration.class,
                        OrionQueryMongoAutoConfiguration.class))
                .withBean("customMongoQueryExecutor", MongoQueryExecutor.class,
                        () -> new MongoQueryExecutor(new MongoTemplate(MongoClients.create(), "test")))
                .run(context -> assertThat(context)
                        .hasSingleBean(MongoQueryExecutor.class)
                        .getBean(MongoQueryExecutor.class)
                        .isSameAs(context.getBean("customMongoQueryExecutor")));
    }
}
