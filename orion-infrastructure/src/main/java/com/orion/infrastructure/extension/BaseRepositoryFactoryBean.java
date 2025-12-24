package com.orion.infrastructure.extension;

import com.orion.core.domain.AggregateRoot;
import com.orion.core.domain.EntityId;
import com.orion.infrastructure.event.DomainEventCollector;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.jpa.repository.support.JpaRepositoryImplementation;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.core.RepositoryInformation;
import org.springframework.data.repository.core.RepositoryMetadata;
import org.springframework.data.repository.core.support.RepositoryFactorySupport;

import java.io.Serializable;

/**
 * 自定义Repository工厂Bean，用于创建BaseRepository实例
 *
 * <p>
 * 通过注入 {@link DomainEventCollector} 实现统一的事件处理机制。
 * </p>
 */
public class BaseRepositoryFactoryBean<T extends Repository<S, ID>, S, ID extends Serializable>
        extends JpaRepositoryFactoryBean<T, S, ID> {

    @Autowired
    private DomainEventCollector domainEventCollector;

    public BaseRepositoryFactoryBean(Class<? extends T> repositoryInterface) {
        super(repositoryInterface);
    }

    @Override
    protected RepositoryFactorySupport createRepositoryFactory(EntityManager entityManager) {
        return new BaseRepositoryFactory(entityManager, domainEventCollector);
    }

    /**
     * 自定义Repository工厂
     */
    private static class BaseRepositoryFactory extends JpaRepositoryFactory {

        private final EntityManager entityManager;
        private final DomainEventCollector domainEventCollector;

        public BaseRepositoryFactory(EntityManager entityManager,
                DomainEventCollector domainEventCollector) {
            super(entityManager);
            this.entityManager = entityManager;
            this.domainEventCollector = domainEventCollector;
        }

        @Override
        protected JpaRepositoryImplementation<?, ?> getTargetRepository(
                RepositoryInformation information, EntityManager entityManager) {

            Class<?> domainType = information.getDomainType();
            Class<?> idType = information.getIdType();

            // 检查是否是AggregateRoot的子类
            if (!AggregateRoot.class.isAssignableFrom(domainType)) {
                return super.getTargetRepository(information, entityManager);
            }

            // 验证ID类型
            if (!EntityId.class.isAssignableFrom(idType)) {
                throw new IllegalArgumentException(
                        String.format("AggregateRoot %s must use EntityId as ID type, but got %s",
                                domainType.getSimpleName(), idType.getSimpleName()));
            }

            JpaEntityInformation<?, ?> entityInformation = getEntityInformation(domainType);

            // 创建BaseRepository实例 - 使用原始类型避免编译时类型检查问题
            return createBaseRepository(entityInformation, entityManager, domainEventCollector);
        }

        /**
         * 创建BaseRepository的辅助方法
         * 使用泛型方法来确保类型安全
         */
        @SuppressWarnings({ "unchecked", "rawtypes" })
        private <T extends AggregateRoot<ID>, ID extends EntityId> BaseRepository<T, ID> createBaseRepository(
                JpaEntityInformation entityInformation,
                EntityManager entityManager,
                DomainEventCollector domainEventCollector) {

            return new BaseRepository<>(entityInformation, entityManager, domainEventCollector);
        }

        @Override
        protected Class<?> getRepositoryBaseClass(RepositoryMetadata metadata) {
            Class<?> domainType = metadata.getDomainType();
            if (AggregateRoot.class.isAssignableFrom(domainType)) {
                return BaseRepository.class;
            }
            return super.getRepositoryBaseClass(metadata);
        }
    }
}