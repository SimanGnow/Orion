package com.orion.query.mongo.config;

import com.orion.query.mongo.MongoQueryExecutor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Mongo 查询工具自动配置。
 * <p>
 * 引入 {@code orion-query-mongo} 且上下文存在 {@link MongoTemplate} 时，自动注册
 * {@link MongoQueryExecutor}；非 Boot / 非 Spring 场景仍可手动构造。
 */
@AutoConfiguration
@ConditionalOnClass({MongoTemplate.class, MongoQueryExecutor.class})
public class OrionQueryMongoAutoConfiguration {

    @Bean
    @ConditionalOnBean(MongoTemplate.class)
    @ConditionalOnMissingBean
    public MongoQueryExecutor mongoQueryExecutor(MongoTemplate mongoTemplate) {
        return new MongoQueryExecutor(mongoTemplate);
    }
}
