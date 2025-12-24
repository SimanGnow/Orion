package com.orion.infrastructure.extension;

import com.orion.core.domain.AggregateRoot;
import com.orion.core.domain.EntityId;
import com.orion.core.event.DomainEvent;
import com.orion.core.exception.RepositoryException;
import com.orion.infrastructure.event.DomainEventCollector;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Optional;

/**
 * 基础仓储类，用于处理带有领域事件发布的聚合根。
 * 继承{@link SimpleJpaRepository}，提供标准JPA操作，同时通过
 * {@link DomainEventCollector} 统一处理领域事件。
 *
 * @param <T>  聚合根类型，必须继承{@link AggregateRoot}
 * @param <ID> 实体ID类型，必须继承{@link EntityId}
 */
@Slf4j
public class BaseRepository<T extends AggregateRoot<ID>, ID extends EntityId>
        extends SimpleJpaRepository<T, ID> {

    private final DomainEventCollector domainEventCollector;
    private final EntityManager entityManager;

    public BaseRepository(JpaEntityInformation<T, ID> entityInformation,
            EntityManager entityManager,
            DomainEventCollector domainEventCollector) {
        super(entityInformation, entityManager);
        this.domainEventCollector = domainEventCollector;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public <S extends T> S save(S entity) {
        log.debug("Saving entity: {} with ID: {}", entity.getClass().getSimpleName(), entity.getId());

        try {
            // 1. 获取未提交的事件
            List<DomainEvent> events = entity.getEvents();

            // 2. 保存聚合根并刷新，确保JPA将@Version等字段回写
            S savedEntity = super.saveAndFlush(entity);

            // 3. 回填事件版本
            if (!CollectionUtils.isEmpty(events)) {
                Long ver = savedEntity.version();
                for (DomainEvent e : events) {
                    e.setVersion(ver);
                }
            }

            // 4. 通过 DomainEventCollector 统一处理事件
            if (!CollectionUtils.isEmpty(events)) {
                domainEventCollector.collectFrom(savedEntity);
            }

            log.debug("Successfully saved entity: {} with ID: {}",
                    entity.getClass().getSimpleName(), entity.getId());

            return savedEntity;

        } catch (Exception e) {
            log.error("Failed to save entity: {} with ID: {}",
                    entity.getClass().getSimpleName(), entity.getId(), e);
            throw new RepositoryException("Failed to save entity", e);
        }
    }

    @Override
    @Transactional
    public void delete(T entity) {
        log.debug("Deleting entity: {} with ID: {}", entity.getClass().getSimpleName(), entity.getId());

        try {
            // 1. 获取删除前的事件
            List<DomainEvent> events = entity.getEvents();

            // 2. 删除实体
            super.delete(entity);

            // 3. 回填事件版本（物理删除时可能无版本增长，此处使用删除前的版本）
            if (!CollectionUtils.isEmpty(events)) {
                Long ver = entity.version();
                for (DomainEvent e : events) {
                    e.setVersion(ver);
                }
            }

            // 4. 通过 DomainEventCollector 统一处理事件
            if (!CollectionUtils.isEmpty(events)) {
                domainEventCollector.collectFrom(entity);
            }

            log.debug("Successfully deleted entity: {} with ID: {}",
                    entity.getClass().getSimpleName(), entity.getId());

        } catch (Exception e) {
            log.error("Failed to delete entity: {} with ID: {}",
                    entity.getClass().getSimpleName(), entity.getId(), e);
            throw new RepositoryException("Failed to delete entity", e);
        }
    }

    @Override
    @Transactional
    public void deleteById(ID id) {
        log.debug("Deleting entity by ID: {}", id);

        Optional<T> entity = findById(id);
        if (entity.isPresent()) {
            delete(entity.get());
        } else {
            log.warn("Entity not found for deletion, ID: {}", id);
            throw new EntityNotFoundException("未找到ID为 " + id + " 的实体");
        }
    }
}
