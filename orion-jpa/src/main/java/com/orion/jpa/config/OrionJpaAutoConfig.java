package com.orion.jpa.config;

import com.orion.core.event.EventStore;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.jpa.extension.BaseRepositoryFactoryBean;
import com.orion.jpa.repository.DomainEventRecordRepository;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.jpa.store.JpaDomainEventStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Slf4j
@AutoConfiguration
@ConditionalOnClass(name = "jakarta.persistence.EntityManager")
@EntityScan(basePackages = "com.orion.jpa.entity")
public class OrionJpaAutoConfig {
    /**
     * 领域仓储配置（使用自定义工厂支持事件收集）
     */
    @Configuration
    @EnableJpaRepositories(
            basePackages = "com.orion.jpa.repository",
            repositoryFactoryBeanClass = BaseRepositoryFactoryBean.class
    )
    static class DomainRepositoryConfig {
    }

    /**
     * 基础设施仓储配置（标准 JPA 仓储）
     */
    @Configuration
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class InfrastructureRepositoryConfig {
    }

    /**
     * 已接收事件仓储
     */
    @Bean
    @ConditionalOnMissingBean(ReceivedEventRepository.class)
    public JpaReceivedEventRepository jpaReceivedEventRepository(
            ReceivedEventJpaRepository jpaRepository) {
        log.info("Configuring JPA received event repository");
        return new JpaReceivedEventRepository(jpaRepository);
    }

    /**
     * JPA 事件存储
     */
    @Bean
    @ConditionalOnMissingBean(EventStore.class)
    public JpaDomainEventStore jpaDomainEventStore(
            DomainEventRecordRepository repository) {
        log.info("Configuring JPA domain event store");
        return new JpaDomainEventStore(repository);
    }
}
