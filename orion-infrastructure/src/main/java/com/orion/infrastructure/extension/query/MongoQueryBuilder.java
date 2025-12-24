package com.orion.infrastructure.extension.query;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Chainable builder for Mongo Query based on Spring Data Criteria.
 * Supports common operators and null-safe addition like MyBatis-Plus wrappers.
 */
public class MongoQueryBuilder {
    private final List<Criteria> ands = new ArrayList<>();
    private final List<Criteria> orGroups = new ArrayList<>();
    private final MongoProjection projection = MongoProjection.create();
    private Sort sort = Sort.unsorted();
    private Document rawDocument; // optional raw filter (JSON/Document); if set, other criteria are still applied via $and

    public static MongoQueryBuilder create() {
        return new MongoQueryBuilder();
    }

    public MongoQueryBuilder sort(Sort sort) {
        if (sort != null && sort.isSorted()) {
            this.sort = sort;
        }
        return this;
    }

    public MongoProjection projection() {
        return projection;
    }

    public MongoQueryBuilder include(String... fields) {
        this.projection.include(fields);
        return this;
    }

    public MongoQueryBuilder exclude(String... fields) {
        this.projection.exclude(fields);
        return this;
    }

    public MongoQueryBuilder raw(Document raw) {
        this.rawDocument = raw;
        return this;
    }

    // --- helpers ---
    private boolean hasText(String v) { return v != null && !v.isBlank(); }

    /**
     * 判定值是否有效：非 null，且如果是字符串则不能为空白。
     */
    private boolean hasValue(Object v) {
        if (v == null) return false;
        if (v instanceof String s) return !s.isBlank();
        return true;
    }

    private Criteria where(String field) { return Criteria.where(field); }

    private void add(Criteria c) { if (c != null) ands.add(c); }

    // --- basic ops (null-safe) ---
    public MongoQueryBuilder eq(String field, Object value) {
        if (hasValue(value)) add(where(field).is(value));
        return this;
    }

    private static <T, R> String propName(PropertyRef<T, R> prop) {
        String n = PropertyRef.name(prop);
        // 将 Java 对象的 id 属性映射为 Mongo 的 _id 字段
        return "id".equals(n) ? "_id" : n;
    }

    public <T, R> MongoQueryBuilder eq(PropertyRef<T, R> prop, Object value) {
        return eq(propName(prop), value);
    }

    public MongoQueryBuilder ne(String field, Object value) {
        if (hasValue(value)) add(where(field).ne(value));
        return this;
    }

    public <T, R> MongoQueryBuilder ne(PropertyRef<T, R> prop, Object value) {
        return ne(propName(prop), value);
    }

    public MongoQueryBuilder gt(String field, Object value) {
        if (hasValue(value)) add(where(field).gt(value));
        return this;
    }

    public <T, R> MongoQueryBuilder gt(PropertyRef<T, R> prop, Object value) {
        return gt(propName(prop), value);
    }

    public MongoQueryBuilder gte(String field, Object value) {
        if (hasValue(value)) add(where(field).gte(value));
        return this;
    }

    public <T, R> MongoQueryBuilder gte(PropertyRef<T, R> prop, Object value) {
        return gte(propName(prop), value);
    }

    public MongoQueryBuilder lt(String field, Object value) {
        if (hasValue(value)) add(where(field).lt(value));
        return this;
    }

    public <T, R> MongoQueryBuilder lt(PropertyRef<T, R> prop, Object value) {
        return lt(propName(prop), value);
    }

    public MongoQueryBuilder lte(String field, Object value) {
        if (hasValue(value)) add(where(field).lte(value));
        return this;
    }

    public <T, R> MongoQueryBuilder lte(PropertyRef<T, R> prop, Object value) {
        return lte(propName(prop), value);
    }

    public MongoQueryBuilder isNull(String field) {
        add(where(field).is(null));
        return this;
    }

    public <T, R> MongoQueryBuilder isNull(PropertyRef<T, R> prop) {
        return isNull(propName(prop));
    }

    public MongoQueryBuilder notNull(String field) {
        add(where(field).ne(null));
        return this;
    }

    public <T, R> MongoQueryBuilder notNull(PropertyRef<T, R> prop) {
        return notNull(propName(prop));
    }

    public MongoQueryBuilder isTrue(String field) {
        add(where(field).is(Boolean.TRUE));
        return this;
    }

    public <T, R> MongoQueryBuilder isTrue(PropertyRef<T, R> prop) {
        return isTrue(propName(prop));
    }

    public MongoQueryBuilder isFalse(String field) {
        add(where(field).is(Boolean.FALSE));
        return this;
    }

    public <T, R> MongoQueryBuilder isFalse(PropertyRef<T, R> prop) {
        return isFalse(propName(prop));
    }

    public MongoQueryBuilder exists(String field, Boolean exists) {
        if (exists != null) add(where(field).exists(exists));
        return this;
    }

    public <T, R> MongoQueryBuilder exists(PropertyRef<T, R> prop, Boolean exists) {
        return exists(propName(prop), exists);
    }

    public MongoQueryBuilder in(String field, Collection<?> values) {
        if (values != null && !values.isEmpty()) add(where(field).in(values));
        return this;
    }

    public <T, R> MongoQueryBuilder in(PropertyRef<T, R> prop, Collection<?> values) {
        return in(propName(prop), values);
    }

    public MongoQueryBuilder notIn(String field, Collection<?> values) {
        if (values != null && !values.isEmpty()) add(where(field).nin(values));
        return this;
    }

    public <T, R> MongoQueryBuilder notIn(PropertyRef<T, R> prop, Collection<?> values) {
        return notIn(propName(prop), values);
    }

    public MongoQueryBuilder contains(String field, String value, boolean ignoreCase) {
        if (hasText(value)) {
            String escaped = Pattern.quote(value.trim());
            Pattern pattern = ignoreCase ? Pattern.compile(escaped, Pattern.CASE_INSENSITIVE) : Pattern.compile(escaped);
            add(where(field).regex(pattern));
        }
        return this;
    }

    public <T, R> MongoQueryBuilder contains(PropertyRef<T, R> prop, String value, boolean ignoreCase) {
        return contains(propName(prop), value, ignoreCase);
    }

    public MongoQueryBuilder startsWith(String field, String value, boolean ignoreCase) {
        if (hasText(value)) {
            String escaped = Pattern.quote(value.trim());
            Pattern pattern = ignoreCase ? Pattern.compile("^" + escaped, Pattern.CASE_INSENSITIVE) : Pattern.compile("^" + escaped);
            add(where(field).regex(pattern));
        }
        return this;
    }

    public <T, R> MongoQueryBuilder startsWith(PropertyRef<T, R> prop, String value, boolean ignoreCase) {
        return startsWith(propName(prop), value, ignoreCase);
    }

    public MongoQueryBuilder endsWith(String field, String value, boolean ignoreCase) {
        if (hasText(value)) {
            String escaped = Pattern.quote(value.trim());
            Pattern pattern = ignoreCase ? Pattern.compile(escaped + "$", Pattern.CASE_INSENSITIVE) : Pattern.compile(escaped + "$");
            add(where(field).regex(pattern));
        }
        return this;
    }

    public <T, R> MongoQueryBuilder endsWith(PropertyRef<T, R> prop, String value, boolean ignoreCase) {
        return endsWith(propName(prop), value, ignoreCase);
    }

    public MongoQueryBuilder between(String field, Object from, Object to) {
        boolean hasFrom = hasValue(from);
        boolean hasTo = hasValue(to);
        if (hasFrom && hasTo) {
            add(where(field).gte(from).lte(to));
        } else if (hasFrom) {
            add(where(field).gte(from));
        } else if (hasTo) {
            add(where(field).lte(to));
        }
        return this;
    }

    public <T, R> MongoQueryBuilder between(PropertyRef<T, R> prop, Object from, Object to) {
        return between(propName(prop), from, to);
    }

    public MongoQueryBuilder elemMatch(String field, Criteria elementCriteria) {
        if (Objects.nonNull(elementCriteria)) add(where(field).elemMatch(elementCriteria));
        return this;
    }

    public MongoQueryBuilder orGroup(java.util.function.Consumer<MongoQueryBuilder> orBuilder) {
        MongoQueryBuilder sub = new MongoQueryBuilder();
        orBuilder.accept(sub);
        if (!sub.ands.isEmpty()) {
            Criteria orCriteria = new Criteria().orOperator(sub.ands.toArray(new Criteria[0]));
            orGroups.add(orCriteria);
        }
        return this;
    }

    /**
     * Build a Spring Data Mongo Query with criteria, projection and sort applied.
     */
    public Query build() {
        Query query;
        if (rawDocument != null) {
            query = new org.springframework.data.mongodb.core.query.BasicQuery(rawDocument);
        } else {
            query = new Query();
        }

        if (!ands.isEmpty()) {
            if (ands.size() == 1) {
                query.addCriteria(ands.getFirst());
            } else {
                query.addCriteria(new Criteria().andOperator(ands.toArray(new Criteria[0])));
            }
        }
        if (!orGroups.isEmpty()) {
            orGroups.forEach(query::addCriteria);
        }
        projection.applyTo(query);
        if (sort != null && sort.isSorted()) {
            query.with(sort);
        }
        return query;
    }
}
