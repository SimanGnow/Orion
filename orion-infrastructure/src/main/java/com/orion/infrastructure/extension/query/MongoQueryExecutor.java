package com.orion.infrastructure.extension.query;

import com.orion.core.application.PageResult;
import com.orion.core.application.PageUtil;
import jakarta.annotation.Resource;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Generic Mongo query executor with builder-friendly API.
 */
@Component
public class MongoQueryExecutor {

    @Resource
    private MongoTemplate mongoTemplate;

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
        // ensure no pagination for count; Query.with(Pageable) would be applied by caller only for list/page
        return mongoTemplate.count(query, collection);
    }

    public long count(Class<?> targetClass, MongoQueryBuilder builder) {
        return count(collectionName(targetClass), builder);
    }

    public <T> PageResult<T> page(String collection, MongoQueryBuilder builder, Pageable pageable, Function<Document, T> mapper) {
        Query baseQuery = builder.build();
        long total = mongoTemplate.count(baseQuery, collection);
        Query pageQuery = baseQuery;
        if (pageable != null) {
            pageQuery = baseQuery.with(pageable);
        }
        List<T> content = mongoTemplate.find(pageQuery, Document.class, collection).stream().map(mapper).toList();
        Page<T> page = new PageImpl<>(content, pageable, total);
        return PageUtil.toPageResult(page);
    }

    public <T> PageResult<T> page(String collection, MongoQueryBuilder builder, Pageable pageable, Class<T> targetClass) {
        Query baseQuery = builder.build();
        long total = mongoTemplate.count(baseQuery, collection);
        Query pageQuery = baseQuery;
        if (pageable != null) {
            pageQuery = baseQuery.with(pageable);
        }
        List<T> content = mongoTemplate.find(pageQuery, targetClass, collection);
        Page<T> page = new PageImpl<>(content, pageable, total);
        return PageUtil.toPageResult(page);
    }

    public <T> PageResult<T> page(Class<T> targetClass, MongoQueryBuilder builder, Pageable pageable) {
        return page(collectionName(targetClass), builder, pageable, targetClass);
    }
}
