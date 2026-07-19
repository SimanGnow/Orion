package com.orion.spring.event;

import com.orion.core.domain.AggregateRoot;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 领域事件收集器的默认实现
 *
 * <p>统一的事件收集入口，负责管理事务同步和事件批处理。
 * 通过 {@link DomainEventBatchPublisher} 处理事件的持久化和发布。</p>
 *
 * <p>工作流程：</p>
 * <ul>
 *   <li>有事务：注册 TransactionSynchronization，在 beforeCommit 阶段持久化到 Outbox 并在事务内发布事件，
 *       确保 @TransactionalEventListener 能够在 AFTER_COMMIT 阶段触发</li>
 *   <li>无事务：立即在新事务中持久化并发布（会记录警告日志，建议使用 @Transactional）</li>
 * </ul>
 *
 * <p>注意：事件发布必须在事务内完成，以便 Spring 的 @TransactionalEventListener 能够正确注册和触发。</p>
 *
 * @see DomainEventCollector
 */
@Slf4j
public class DefaultDomainEventCollector implements DomainEventCollector {

    private final DomainEventBatchPublisher batchProcessor;
    private final InTransactionProjectionDispatcher inTransactionDispatcher;
    private static final String KEY = DefaultDomainEventCollector.class.getName();

    /**
     * 事件桶，用于在事务内收集事件
     */
    private static final class Bucket {
        private final List<DomainEventEnvelope> envelopes = new ArrayList<>();
    }

    public DefaultDomainEventCollector(DomainEventBatchPublisher batchProcessor,
                                       InTransactionProjectionDispatcher inTransactionDispatcher) {
        this.batchProcessor = batchProcessor;
        this.inTransactionDispatcher = inTransactionDispatcher;
    }

    /**
     * 获取或创建当前事务的事件桶
     */
    private Bucket bucket() {
        Bucket bucket = (Bucket) TransactionSynchronizationManager.getResource(KEY);
        if (bucket == null) {
            bucket = new Bucket();
            TransactionSynchronizationManager.bindResource(KEY, bucket);
            Bucket finalBucket = bucket;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    if (finalBucket.envelopes.isEmpty()) {
                        return;
                    }
                    log.debug("Persisting and publishing {} event envelopes before commit",
                            finalBucket.envelopes.size());
                    // 在事务提交前处理事件，确保 @TransactionalEventListener 能够触发
                    batchProcessor.persistAndPublish(finalBucket.envelopes);
                    // C2: 同事务投影派发（IN_TRANSACTION，命令事务内、persistAndPublish 之后；
                    // 异常原样抛 -> 命令事务回滚：写模型 + 读模型 + Outbox 一并回滚）
                    inTransactionDispatcher.dispatch(finalBucket.envelopes);
                }

                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(KEY);
                }
            });
        }
        return bucket;
    }

    /**
     * 从聚合根收集事件
     *
     * @param entity 聚合根实体
     */
    @Override
    public void collectFrom(Object entity) {
        if (!(entity instanceof AggregateRoot<?> aggregate)) {
            return;
        }

        List<DomainEvent> events = aggregate.getEvents();
        if (CollectionUtils.isEmpty(events)) {
            return;
        }

        DomainEventEnvelope envelope = new DomainEventEnvelope(
                aggregate.getClass(),
                aggregate.getId(),
                new ArrayList<>(events)
        );
        aggregate.clearEvents();

        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            log.debug("No active transaction, handling {} events immediately", events.size());
            handleWithoutTransaction(envelope);
            return;
        }

        log.trace("Collecting {} events from {} into transaction bucket",
                events.size(), aggregate.getClass().getSimpleName());
        bucket().envelopes.add(envelope);
    }

    /**
     * 无事务场景：立即持久化并发布
     *
     * <p>警告：此场景下 Outbox 与业务操作不在同一事务中，可能导致不一致。
     * 建议在调用仓储操作时始终使用 @Transactional 注解。</p>
     */
    private void handleWithoutTransaction(DomainEventEnvelope envelope) {
        log.warn("Processing events without active transaction for aggregate: {}. " +
                        "This may lead to inconsistency between business data and Outbox. " +
                        "Consider using @Transactional annotation.",
                envelope.aggregateType().getSimpleName());

        // C2: 先做同事务投影 gate 2 检查（无活动事务 + 有 IN_TRANSACTION 投影 -> fail-fast，不退化另开事务）
        inTransactionDispatcher.dispatch(List.of(envelope));
        // 在新事务中持久化并发布事件
        batchProcessor.persistAndPublish(List.of(envelope));
    }
}