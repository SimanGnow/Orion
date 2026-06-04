package com.orion.jpa.extension;

import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @deprecated 已迁至 {@link com.orion.query.jpa.ReadDb}。本类为兼容旧 import 的 {@code @Deprecated}
 * 转发壳：自 P1-5 起不再自动注册为 Spring Bean。请更新 import，并改用 Spring Data JPA
 * {@code QuerydslPredicateExecutor} + {@link com.orion.query.jpa.QuerydslWrapper}；仍需本类时注册为
 * Bean 即可（构造注入 {@link EntityManager}）。
 */
@Deprecated
public class ReadDb extends com.orion.query.jpa.ReadDb {

    private static final Logger log = LoggerFactory.getLogger(ReadDb.class);

    public ReadDb(EntityManager entityManager) {
        super(entityManager);
        log.warn("com.orion.jpa.extension.ReadDb 已迁至 com.orion.query.jpa.ReadDb，请更新 import。");
    }
}
