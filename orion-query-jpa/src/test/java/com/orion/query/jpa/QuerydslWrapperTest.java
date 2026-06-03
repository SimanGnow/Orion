package com.orion.query.jpa;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.ComparablePath;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.StringPath;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link QuerydslWrapper} 纯单测：仅依赖 querydsl-core 的泛型 path 表达式，无需 JPA / 实体 / Q 类。
 */
class QuerydslWrapperTest {

    private static final StringPath NAME = Expressions.stringPath("name");
    private static final ComparablePath<Integer> AGE = Expressions.comparablePath(Integer.class, "age");

    private static BooleanBuilder predicate(QuerydslWrapper wrapper) {
        return (BooleanBuilder) wrapper.build();
    }

    @Test
    void eqAppendsWhenValuePresentAndSkipsNull() {
        assertThat(predicate(QuerydslWrapper.create().eq(NAME, "John")).hasValue()).isTrue();
        assertThat(predicate(QuerydslWrapper.create().eq(NAME, "John")).toString()).contains("name = John");

        assertThat(predicate(QuerydslWrapper.create().eq(NAME, null)).hasValue()).isFalse();
    }

    @Test
    void conditionOverloadSkipsWhenConditionFalse() {
        assertThat(predicate(QuerydslWrapper.create().eq(false, NAME, "John")).hasValue()).isFalse();
        assertThat(predicate(QuerydslWrapper.create().eq(true, NAME, "John")).hasValue()).isTrue();
    }

    @Test
    void likeTrimsAndSkipsBlank() {
        assertThat(predicate(QuerydslWrapper.create().like(NAME, "   ")).hasValue()).isFalse();
        assertThat(predicate(QuerydslWrapper.create().like(NAME, null)).hasValue()).isFalse();
        assertThat(predicate(QuerydslWrapper.create().like(NAME, "Jo")).toString()).contains("Jo");
    }

    @Test
    void inSkipsNullAndEmptyCollection() {
        assertThat(predicate(QuerydslWrapper.create().in(NAME, null)).hasValue()).isFalse();
        assertThat(predicate(QuerydslWrapper.create().in(NAME, List.of())).hasValue()).isFalse();
        assertThat(predicate(QuerydslWrapper.create().in(NAME, List.of("a", "b"))).toString())
                .contains("name in [a, b]");
    }

    @Test
    void betweenHandlesBothBoundsSingleBoundAndNeither() {
        assertThat(predicate(QuerydslWrapper.create().between(AGE, 1, 10)).toString())
                .contains("age between 1 and 10");
        // 仅下界 → goe
        assertThat(predicate(QuerydslWrapper.create().between(AGE, 1, null)).toString())
                .contains("age >= 1");
        // 仅上界 → loe
        assertThat(predicate(QuerydslWrapper.create().between(AGE, null, 10)).toString())
                .contains("age <= 10");
        // 两端皆 null → 不追加
        assertThat(predicate(QuerydslWrapper.create().between(AGE, null, null)).hasValue()).isFalse();
    }

    @Test
    void comparatorsAppendExpectedOperators() {
        assertThat(predicate(QuerydslWrapper.create().gt(AGE, 5)).toString()).contains("age > 5");
        assertThat(predicate(QuerydslWrapper.create().ge(AGE, 5)).toString()).contains("age >= 5");
        assertThat(predicate(QuerydslWrapper.create().lt(AGE, 5)).toString()).contains("age < 5");
        assertThat(predicate(QuerydslWrapper.create().le(AGE, 5)).toString()).contains("age <= 5");
        assertThat(predicate(QuerydslWrapper.create().gt(AGE, null)).hasValue()).isFalse();
    }

    @Test
    void andOrComposeMultipleConditions() {
        BooleanBuilder both = predicate(QuerydslWrapper.create()
                .eq(NAME, "John")
                .gt(AGE, 18));
        assertThat(both.toString()).contains("name = John").contains("age > 18");

        BooleanBuilder or = predicate(QuerydslWrapper.create()
                .or(NAME.eq("a"))
                .or(NAME.eq("b")));
        assertThat(or.toString()).contains("||");
    }

    @Test
    void isNullAndIsNotNull() {
        assertThat(predicate(QuerydslWrapper.create().isNull(NAME)).toString()).contains("name is null");
        assertThat(predicate(QuerydslWrapper.create().isNotNull(NAME)).toString()).contains("name is not null");
    }
}
