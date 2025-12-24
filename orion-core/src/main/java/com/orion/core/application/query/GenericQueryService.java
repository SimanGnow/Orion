package com.orion.core.application.query;

import com.querydsl.core.types.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.querydsl.QuerydslPredicateExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 通用查询服务：基于 QuerydslPredicateExecutor 提供类型安全、可复用的查询能力。
 */
@Service
public class GenericQueryService {

    @Transactional(readOnly = true)
    public <Q, E> Page<E> queryPage(QuerydslPredicateExecutor<E> executor,
                                    QuerySpecification<Q, E> spec,
                                    Q queryDto,
                                    Pageable pageable) {
        Predicate predicate = spec.toPredicate(queryDto);
        return executor.findAll(predicate, pageable);
    }

    @Transactional(readOnly = true)
    public <Q, E, V> Page<V> queryPage(QuerydslPredicateExecutor<E> executor,
                                       QuerySpecification<Q, E> spec,
                                       Q queryDto,
                                       Pageable pageable,
                                       Function<E, V> mapper) {
        Page<E> page = queryPage(executor, spec, queryDto, pageable);
        List<V> mapped = page.getContent().stream().map(mapper).toList();
        return new PageImpl<>(mapped, page.getPageable(), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public <Q, E> List<E> queryList(QuerydslPredicateExecutor<E> executor,
                                    QuerySpecification<Q, E> spec,
                                    Q queryDto,
                                    Sort sort) {
        Predicate predicate = spec.toPredicate(queryDto);
        Iterable<E> iterable = executor.findAll(predicate, sort);
        List<E> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    @Transactional(readOnly = true)
    public <Q, E, V> List<V> queryList(QuerydslPredicateExecutor<E> executor,
                                       QuerySpecification<Q, E> spec,
                                       Q queryDto,
                                       Sort sort,
                                       Function<E, V> mapper) {
        return queryList(executor, spec, queryDto, sort)
                .stream().map(mapper).toList();
    }

    @Transactional(readOnly = true)
    public <Q, E> Optional<E> queryOne(QuerydslPredicateExecutor<E> executor,
                                       QuerySpecification<Q, E> spec,
                                       Q queryDto) {
        Predicate predicate = spec.toPredicate(queryDto);
        return executor.findOne(predicate);
    }

    @Transactional(readOnly = true)
    public <Q, E, V> Optional<V> queryOne(QuerydslPredicateExecutor<E> executor,
                                          QuerySpecification<Q, E> spec,
                                          Q queryDto,
                                          Function<E, V> mapper) {
        return queryOne(executor, spec, queryDto).map(mapper);
    }

    @Transactional(readOnly = true)
    public <Q, E> long count(QuerydslPredicateExecutor<E> executor,
                             QuerySpecification<Q, E> spec,
                             Q queryDto) {
        Predicate predicate = spec.toPredicate(queryDto);
        return executor.count(predicate);
    }
}

