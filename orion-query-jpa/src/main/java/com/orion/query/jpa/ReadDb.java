package com.orion.query.jpa;

import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.EntityPathBase;
import com.querydsl.core.types.dsl.PathBuilder;
import com.querydsl.core.types.dsl.Wildcard;
import com.querydsl.jpa.JPQLQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.support.Querydsl;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * @deprecated P1-5 起迁入 {@code orion-query-jpa}，且<b>不再自动注册为 Spring Bean</b>。
 * 若仍需本类，将其注册为 Bean 即可（构造注入 {@link EntityManager}，自建独立 {@link JPAQueryFactory}，
 * 不依赖任何静态上下文，注册即用）；推荐改用 Spring Data JPA 的 {@code QuerydslPredicateExecutor}
 * + {@link QuerydslWrapper}。
 */
@Deprecated
public class ReadDb {

    private static final Logger log = LoggerFactory.getLogger(ReadDb.class);

    private final EntityManager entityManager;
    private final JPAQueryFactory factory;

    public ReadDb(EntityManager entityManager) {
        log.warn("ReadDb 已废弃：自 P1-5 迁入 orion-query-jpa；如仍需使用请注册为 Bean（构造注入 EntityManager），"
                + "或改用 Spring Data JPA QuerydslPredicateExecutor + QuerydslWrapper。");
        this.entityManager = entityManager;
        this.factory = new JPAQueryFactory(entityManager);
    }

    private JPAQueryFactory factory() {
        return factory;
    }

    private <T> Querydsl querydsl(EntityPathBase<T> root) {
        PathBuilder<T> path = new PathBuilder<>(root.getType(), root.getMetadata().getName());
        return new Querydsl(entityManager, path);
    }

    @Transactional(readOnly = true)
    public <T> Page<T> page(EntityPathBase<T> root, Predicate predicate, Pageable pageable) {
        JPAQueryFactory f = factory();
        Querydsl qdsl = querydsl(root);

        JPQLQuery<T> select = f.selectFrom(root);
        if (predicate != null) {
            select = select.where(predicate);
        }

        JPQLQuery<Long> countQuery = f.select(Wildcard.count).from(root);
        if (predicate != null) {
            countQuery = countQuery.where(predicate);
        }
        Long total = countQuery.fetchOne();
        long totalElements = total == null ? 0 : total;

        JPQLQuery<T> sorted = qdsl.applySorting(pageable.getSort(), select);
        List<T> content = sorted
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        return new PageImpl<>(content, pageable, totalElements);
    }

    @Transactional(readOnly = true)
    public <T, V> Page<V> page(EntityPathBase<T> root, Predicate predicate, Pageable pageable, Function<T, V> mapper) {
        Page<T> page = page(root, predicate, pageable);
        List<V> mapped = page.getContent().stream().map(mapper).toList();
        return new PageImpl<>(mapped, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public <T> Page<T> page(EntityPathBase<T> root, QuerydslWrapper wrapper, Pageable pageable) {
        Predicate p = wrapper == null ? null : wrapper.build();
        return page(root, p, pageable);
    }

    @Transactional(readOnly = true)
    public <T, V> Page<V> page(EntityPathBase<T> root, QuerydslWrapper wrapper, Pageable pageable, Function<T, V> mapper) {
        Page<T> page = page(root, wrapper, pageable);
        List<V> mapped = page.getContent().stream().map(mapper).toList();
        return new PageImpl<>(mapped, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public <T> List<T> list(EntityPathBase<T> root, Predicate predicate, Sort sort) {
        JPAQueryFactory f = factory();
        Querydsl qdsl = querydsl(root);

        JPQLQuery<T> query = f.selectFrom(root);
        if (predicate != null) {
            query = query.where(predicate);
        }

        JPQLQuery<T> sorted = qdsl.applySorting(sort, query);
        return sorted.fetch();
    }

    @Transactional(readOnly = true)
    public <T, V> List<V> list(EntityPathBase<T> root, Predicate predicate, Sort sort, Function<T, V> mapper) {
        List<T> list = list(root, predicate, sort);
        List<V> mapped = new ArrayList<>(list.size());
        list.forEach(e -> mapped.add(mapper.apply(e)));
        return mapped;
    }

    @Transactional(readOnly = true)
    public <T> Optional<T> one(EntityPathBase<T> root, Predicate predicate) {
        JPAQueryFactory f = factory();
        JPQLQuery<T> oneQuery = f.selectFrom(root);
        if (predicate != null) {
            oneQuery = oneQuery.where(predicate);
        }
        T one = oneQuery.fetchOne();
        return Optional.ofNullable(one);
    }

    @Transactional(readOnly = true)
    public <T> long count(EntityPathBase<T> root, Predicate predicate) {
        JPAQueryFactory f = factory();
        JPQLQuery<Long> countQuery = f.select(Wildcard.count).from(root);
        if (predicate != null) {
            countQuery = countQuery.where(predicate);
        }
        Long total = countQuery.fetchOne();
        return total == null ? 0L : total;
    }
}
