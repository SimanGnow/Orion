package com.orion.query.mongo;

import org.bson.Document;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Mongo 查询执行器。
 * <p>
 * 不使用 {@code @Component}——应由 starter AutoConfiguration 注册为 Bean 并注入 {@link MongoTemplate}。
 *
 * @author simanOne
 * @since 2024/10/5
 */
public class MongoQueryExecutor {

    private final MongoTemplate mongoTemplate;

    public MongoQueryExecutor(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    private String collectionName(Class<?> targetClass) {
        return mongoTemplate.getCollectionName(targetClass);
    }

    public <T> Optional<T> single(String collection, MongoQueryBuilder builder, Function<Document, T> mapper) {
        Query query = builder.build();
        Document doc = mongoTemplate.findOne(query, Document.class, collection);
        return Optional.ofNullable(doc).map(mapper);
    }

    public <T> Optional<T> single(String collection, MongoQueryBuilder builder, Class<T> targetClass) {
        Query query = builder.build();
        T doc = mongoTemplate.findOne(query, targetClass, collection);
        return Optional.ofNullable(doc);
    }

    public <T> Optional<T> single(Class<T> targetClass, MongoQueryBuilder builder) {
        return single(collectionName(targetClass), builder, targetClass);
    }

    public <T> List<T> list(String collection, MongoQueryBuilder builder, Pageable pageable, Function<Document, T> mapper) {
        Query query = builder.build();
        if (pageable != null) {
            query.with(pageable);
        }
        return mongoTemplate.find(query, Document.class, collection).stream().map(mapper).toList();
    }

    public <T> List<T> list(String collection, MongoQueryBuilder builder, Pageable pageable, Class<T> targetClass) {
        Query query = builder.build();
        if (pageable != null) {
            query.with(pageable);
        }
        return mongoTemplate.find(query, targetClass, collection);
    }

    public <T> List<T> list(Class<T> targetClass, MongoQueryBuilder builder, Pageable pageable) {
        return list(collectionName(targetClass), builder, pageable, targetClass);
    }

    public long count(String collection, MongoQueryBuilder builder) {
        Query query = builder.build();
        return mongoTemplate.count(query, collection);
    }

    public long count(Class<?> targetClass, MongoQueryBuilder builder) {
        return count(collectionName(targetClass), builder);
    }
}
