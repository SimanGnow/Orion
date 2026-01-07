package com.orion.jpa.extension;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;

@Component
@Deprecated
public class QueryDslHelper implements ApplicationContextAware {
    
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