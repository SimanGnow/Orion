package com.orion.jpa.extension;

import com.orion.core.domain.AggregateRoot;
import com.orion.core.domain.EntityId;
import com.orion.core.event.DomainEventCollector;
import jakarta.persistence.EntityManager;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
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
 */
public class BaseRepositoryFactoryBean<T extends Repository<S, ID>, S, ID extends Serializable>
        extends JpaRepositoryFactoryBean<T, S, ID> {

    @Autowired
    private DomainEventCollector domainEventCollector;

    public BaseRepositoryFactoryBean(Class<? extends T> repositoryInterface) {
        super(repositoryInterface);
    }

    @Override
    protected RepositoryFactorySupport createRepositoryFactory(@NonNull EntityManager entityManager) {
        return new BaseRepositoryFactory(entityManager, domainEventCollector);
    }

    /**
     * 自定义Repository工厂
     */
    @Slf4j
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
        @NonNull
        protected JpaRepositoryImplementation<?, ?> getTargetRepository(
                RepositoryInformation information, @NonNull EntityManager entityManager) {

            Class<?> domainType = information.getDomainType();
            Class<?> idType = information.getIdType();

            // 检查是否是AggregateRoot的子类
            if (!AggregateRoot.class.isAssignableFrom(domainType)) {
                log.debug("实体 {} 不是 AggregateRoot，使用标准 SimpleJpaRepository（不支持领域事件）",
                          domainType.getSimpleName());
                return super.getTargetRepository(information, entityManager);
            }

            // 验证ID类型
            if (!EntityId.class.isAssignableFrom(idType)) {
                throw new IllegalArgumentException(
                        String.format("AggregateRoot %s 必须使用 EntityId 作为 ID 类型，但实际类型为 %s",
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