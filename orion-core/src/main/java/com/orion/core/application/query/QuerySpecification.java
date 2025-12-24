package com.orion.core.application.query;

import com.querydsl.core.types.Predicate;

/**
 * 通用查询规范接口：将查询DTO转换为 QueryDSL Predicate。
 * 保持领域层纯净，放置于应用/公共层供复用。
 */
public interface QuerySpecification<Q, T> {
    /**
     * 将查询参数转换为 QueryDSL Predicate
     */
    Predicate toPredicate(Q queryDto);
}

