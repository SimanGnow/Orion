package com.orion.core.application.query;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.BooleanExpression;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 轻量 Predicate 构造器，简化动态条件拼接，类似 MyBatis-Plus 的 Wrapper。
 * 使用方式：
 * <pre>
 * Predicate p = QPredicates.builder()
 *      .add(qry.getTitle(), v -> q.title.containsIgnoreCase(v))
 *      .add(qry.getStatus(), v -> q.status.eq(Status.fromCode(v)))
 *      .buildAnd();
 * </pre>
 */
public class QPredicates {
    private final List<BooleanExpression> predicates = new ArrayList<>();

    public static QPredicates builder() {
        return new QPredicates();
    }

    /**
     * 针对单值条件：当 value 不为空时，追加表达式
     */
    public <V> QPredicates add(V value, Function<V, BooleanExpression> expressionSupplier) {
        if (value instanceof String s) {
            if (s != null && !s.isBlank()) {
                predicates.add(expressionSupplier.apply(value));
            }
        } else if (Objects.nonNull(value)) {
            predicates.add(expressionSupplier.apply(value));
        }
        return this;
    }

    /**
     * 针对集合条件：当 values 非空时，追加表达式
     */
    public <V> QPredicates add(Collection<V> values, Function<Collection<V>, BooleanExpression> expressionSupplier) {
        if (values != null && !values.isEmpty()) {
            predicates.add(expressionSupplier.apply(values));
        }
        return this;
    }

    /**
     * 以 AND 方式拼接所有条件
     */
    public Predicate buildAnd() {
        BooleanBuilder builder = new BooleanBuilder();
        predicates.forEach(builder::and);
        return builder;
    }

    /**
     * 以 OR 方式拼接所有条件
     */
    public Predicate buildOr() {
        BooleanBuilder builder = new BooleanBuilder();
        predicates.forEach(builder::or);
        return builder;
    }
}

