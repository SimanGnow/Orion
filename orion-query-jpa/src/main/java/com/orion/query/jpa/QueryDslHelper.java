package com.orion.query.jpa;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

/**
 * @deprecated P1-5 起迁入 {@code orion-query-jpa}，且<b>不再自动注册为 Spring Bean</b>。
 * 请直接注入 {@link JPAQueryFactory}，或改用 Spring Data JPA 的 {@code QuerydslPredicateExecutor}；
 * 若仍需本类，须自行将其注册为 Bean 以触发 {@link #setApplicationContext}。
 */
@Deprecated
public class QueryDslHelper implements ApplicationContextAware {

    private static final Logger log = LoggerFactory.getLogger(QueryDslHelper.class);

    static {
        log.warn("QueryDslHelper 已废弃：自 P1-5 起迁入 orion-query-jpa 且不再自动注册为 Spring Bean，"
                + "请注入 JPAQueryFactory 或改用 Spring Data JPA QuerydslPredicateExecutor。");
    }

    private static ApplicationContext applicationContext;
    private static volatile JPAQueryFactory jpaQueryFactory;

    @Override
    public void setApplicationContext(ApplicationContext context) throws BeansException {
        QueryDslHelper.applicationContext = context;
    }

    /**
     * 获取JPAQueryFactory实例（懒加载单例）
     */
    public static JPAQueryFactory queryFactory() {
        if (jpaQueryFactory == null) {
            synchronized (QueryDslHelper.class) {
                if (jpaQueryFactory == null) {
                    EntityManager entityManager = applicationContext.getBean(EntityManager.class);
                    jpaQueryFactory = new JPAQueryFactory(entityManager);
                }
            }
        }
        return jpaQueryFactory;
    }

    /**
     * 直接获取EntityManager
     */
    public static EntityManager entityManager() {
        return applicationContext.getBean(EntityManager.class);
    }

    /**
     * 重置工厂（主要用于测试）
     */
    public static void reset() {
        jpaQueryFactory = null;
    }
}
