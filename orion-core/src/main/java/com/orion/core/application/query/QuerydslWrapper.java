package com.orion.core.application.query;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.*;
import org.apache.commons.lang3.StringUtils;

import java.util.Collection;

public class QuerydslWrapper {
    private final BooleanBuilder builder = new BooleanBuilder();

    public static QuerydslWrapper create() {
        return new QuerydslWrapper();
    }

    public Predicate build() {
        return builder;
    }

    public QuerydslWrapper and(Predicate predicate) {
        if (predicate != null) {
            builder.and(predicate);
        }
        return this;
    }

    public QuerydslWrapper or(Predicate predicate) {
        if (predicate != null) {
            builder.or(predicate);
        }
        return this;
    }

    /**
     * 等值匹配（值不为 null 时追加条件）
     */
    public <T> QuerydslWrapper eq(SimpleExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.eq(value));
        }
        return this;
    }

    /**
     * 等值匹配（condition 为 true 且值不为 null 时追加条件）
     */
    public <T> QuerydslWrapper eq(boolean condition, SimpleExpression<T> path, T value) {
        if (condition) {
            eq(path, value);
        }
        return this;
    }

    public <T> QuerydslWrapper ne(SimpleExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.ne(value));
        }
        return this;
    }

    public <T> QuerydslWrapper ne(boolean condition, SimpleExpression<T> path, T value) {
        if (condition) {
            ne(path, value);
        }
        return this;
    }

    public QuerydslWrapper like(StringExpression path, String value) {
        if (StringUtils.isNotBlank(value)) {
            builder.and(path.containsIgnoreCase(value.trim()));
        }
        return this;
    }

    public QuerydslWrapper like(boolean condition, StringExpression path, String value) {
        if (condition) {
            like(path, value);
        }
        return this;
    }

    public QuerydslWrapper startsWith(StringExpression path, String value) {
        if (StringUtils.isNotBlank(value)) {
            builder.and(path.startsWithIgnoreCase(value.trim()));
        }
        return this;
    }

    public QuerydslWrapper startsWith(boolean condition, StringExpression path, String value) {
        if (condition) {
            startsWith(path, value);
        }
        return this;
    }

    public QuerydslWrapper endsWith(StringExpression path, String value) {
        if (StringUtils.isNotBlank(value)) {
            builder.and(path.endsWithIgnoreCase(value.trim()));
        }
        return this;
    }

    public QuerydslWrapper endsWith(boolean condition, StringExpression path, String value) {
        if (condition) {
            endsWith(path, value);
        }
        return this;
    }

    public <T> QuerydslWrapper in(SimpleExpression<T> path, Collection<T> values) {
        if (values != null && !values.isEmpty()) {
            builder.and(path.in(values));
        }
        return this;
    }

    public <T> QuerydslWrapper in(boolean condition, SimpleExpression<T> path, Collection<T> values) {
        if (condition) {
            in(path, values);
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper between(ComparableExpression<T> path, T from, T to) {
        if (from != null && to != null) {
            builder.and(path.between(from, to));
        } else if (from != null) {
            builder.and(path.goe(from));
        } else if (to != null) {
            builder.and(path.loe(to));
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper between(boolean condition, ComparableExpression<T> path, T from, T to) {
        if (condition) {
            between(path, from, to);
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper gt(ComparableExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.gt(value));
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper gt(boolean condition, ComparableExpression<T> path, T value) {
        if (condition) {
            gt(path, value);
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper ge(ComparableExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.goe(value));
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper ge(boolean condition, ComparableExpression<T> path, T value) {
        if (condition) {
            ge(path, value);
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper lt(ComparableExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.lt(value));
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper lt(boolean condition, ComparableExpression<T> path, T value) {
        if (condition) {
            lt(path, value);
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper le(ComparableExpression<T> path, T value) {
        if (value != null) {
            builder.and(path.loe(value));
        }
        return this;
    }

    public <T extends Comparable<?>> QuerydslWrapper le(boolean condition, ComparableExpression<T> path, T value) {
        if (condition) {
            le(path, value);
        }
        return this;
    }

    public QuerydslWrapper isNull(SimpleExpression<?> path) {
        builder.and(path.isNull());
        return this;
    }

    public QuerydslWrapper isNull(boolean condition, SimpleExpression<?> path) {
        if (condition) {
            builder.and(path.isNull());
        }
        return this;
    }

    public QuerydslWrapper isNotNull(SimpleExpression<?> path) {
        builder.and(path.isNotNull());
        return this;
    }

    public QuerydslWrapper isNotNull(boolean condition, SimpleExpression<?> path) {
        if (condition) {
            builder.and(path.isNotNull());
        }
        return this;
    }
}
