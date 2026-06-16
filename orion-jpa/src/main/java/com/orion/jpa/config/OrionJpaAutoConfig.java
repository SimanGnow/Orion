package com.orion.jpa.config;

import com.orion.core.event.EventStore;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.jpa.config.properties.OrionJpaProperties;
import com.orion.jpa.extension.BaseRepositoryFactoryBean;
import com.orion.jpa.repository.DomainEventRecordRepository;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.jpa.store.JpaDomainEventStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Orion JPA 自动配置
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@Slf4j
@AutoConfiguration
@ConditionalOnClass(name = "jakarta.persistence.EntityManager")
@EntityScan(basePackages = "com.orion.jpa.entity")
@EnableConfigurationProperties(OrionJpaProperties.class)
@ConditionalOnProperty(prefix = "orion.jpa", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OrionJpaAutoConfig {

    /**
     * 框架内部仓储配置
     */
    @Configuration
    @EnableJpaRepositories(
            basePackages = "com.orion.jpa.repository"
    )
    static class InternalRepositoryConfig {
        public InternalRepositoryConfig() {
        }
    }

    /**
     * 业务领域仓储配置
     *
     * <p>使用 BaseRepositoryFactoryBean 以支持领域事件自动收集。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "orion.jpa", name = "domain-repository")
    @EnableJpaRepositories(
            basePackages = "${orion.jpa.domain-repository}",
            repositoryFactoryBeanClass = BaseRepositoryFactoryBean.class
    )
    static class DomainRepositoryConfig {
        public DomainRepositoryConfig() {
            log.info("Orion JPA 仓储配置已加载 (orion.jpa.domain-repository)");
        }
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
            DomainEventRecordRepository repository,
            ObjectProvider<EventTypeRegistry> eventTypeRegistry) {
        log.info("Configuring JPA domain event store");
        // P2-10：注入可选 EventTypeRegistry（starter-core 装配时在场）→ 事件溯源加载走 upgrade-on-read；缺席则 className 回退
        return new JpaDomainEventStore(repository, eventTypeRegistry.getIfAvailable());
    }
}
