package com.orion.outbox.jpa.config;

import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import com.orion.lock.DistributedLock;
import com.orion.outbox.core.port.DefaultWorkerIdGenerator;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.compensator.EventCompensator;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import com.orion.outbox.jpa.admin.OutboxAdmin;
import com.orion.outbox.jpa.compensator.JpaEventCompensator;
import com.orion.outbox.jpa.factory.JpaOutboxEventFactory;
import com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader;
import com.orion.outbox.jpa.recovery.CompensationStartupRecovery;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.outbox.jpa.scheduler.CompensationScheduler;
import com.orion.outbox.jpa.scheduler.OutboxSchedulerProperties;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.outbox.jpa.service.JpaOutboxFindNextRetry;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.List;

/**
 * Outbox 自动配置类
 * <p>
 * 负责配置 Outbox 模式相关的组件：
 * <ul>
 *   <li>JPA 实体扫描</li>
 *   <li>JPA 仓储扫描</li>
 *   <li>Outbox 服务组件</li>
 *   <li>事件补偿器</li>
 *   <li>补偿调度器</li>
 * </ul>
 */
@Slf4j
@AutoConfiguration
@ConditionalOnClass(JpaEventCompensator.class)
@ConditionalOnProperty(prefix = "orion.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(OutboxSchedulerProperties.class)
@EntityScan(basePackages = "com.orion.outbox.jpa.entity")
@EnableJpaRepositories(basePackages = "com.orion.outbox.jpa.repository")
@EnableScheduling
public class OutboxJpaAutoConfig {

    /**
     * 配置 JPA Outbox 事件工厂
     */
    @Bean
    @ConditionalOnMissingBean
    public JpaOutboxEventFactory jpaOutboxEventFactory() {
        log.info("配置 JpaOutboxEventFactory");
        return new JpaOutboxEventFactory();
    }

    /**
     * 配置 JPA Outbox 事件服务
     */
    @Bean
    @ConditionalOnMissingBean(OutboxEventService.class)
    public JpaOutboxEventService jpaOutboxEventService(
            OutboxEventRepository repository) {
        log.info("配置 JpaOutboxEventService");
        return new JpaOutboxEventService(repository);
    }

    /**
     * 配置 JPA Outbox 查询服务
     */
    @Bean
    @ConditionalOnMissingBean(OutboxFindNextRetry.class)
    public JpaOutboxFindNextRetry jpaOutboxFindNextRetry() {
        log.info("配置 JpaOutboxFindNextRetry");
        return new JpaOutboxFindNextRetry();
    }

    /**
     * 配置 JPA Outbox 事件映射器
     * <p>P2-4：注入 {@link com.orion.event.core.registry.EventTypeRegistry}（经 {@link ObjectProvider}，
     * 缺席时退回 {@code event_class} 纯反射，兼容无 starter-core 装配场景）。
     */
    @Bean
    @ConditionalOnMissingBean(OutboxEventMapper.class)
    public JpaOutboxEventMapper jpaOutboxEventMapper(
            ObjectProvider<com.orion.event.core.registry.EventTypeRegistry> eventTypeRegistry) {
        log.info("配置 JpaOutboxEventMapper");
        return new JpaOutboxEventMapper(eventTypeRegistry.getIfAvailable());
    }

    /** 注册 U2 持久化 publisher 使用的调用方事务绑定 writer。 */
    @Bean
    @ConditionalOnMissingBean(OutboxDeliveryWriter.class)
    public JpaOutboxDeliveryWriter jpaOutboxDeliveryWriter(OutboxEventRepository repository) {
        log.info("配置 JpaOutboxDeliveryWriter");
        return new JpaOutboxDeliveryWriter(repository);
    }

    /** 注册 AFTER_COMMIT 和补偿路径共同使用的快照权威读取器。 */
    @Bean
    @ConditionalOnMissingBean(OutboxDeliveryReader.class)
    public JpaOutboxDeliveryReader jpaOutboxDeliveryReader(
            OutboxEventRepository repository,
            OutboxEventMapper eventMapper) {
        log.info("配置 JpaOutboxDeliveryReader");
        return new JpaOutboxDeliveryReader(repository, eventMapper);
    }

    /**
     * 注册唯一的快照 dispatcher。仅使用 LOCAL 的应用可以没有中性 broker；
     * 多于一个则非法，因为持久化目标不允许动态路由回退。
     */
    @Bean
    @ConditionalOnMissingBean(OutboxChannelPublisher.class)
    public DefaultOutboxChannelPublisher defaultOutboxChannelPublisher(
            com.orion.event.core.domain.EventDispatcher eventDispatcher,
            ObjectProvider<EventTransport> distributedPublishers,
            ObjectProvider<ReceiptAwareEventExecutor> receiptExecutor) {
        List<EventTransport> candidates = distributedPublishers.orderedStream().toList();
        if (candidates.size() > 1) {
            throw new IllegalStateException(
                    "At most one EventTransport may be active for U2 snapshot dispatch; found "
                            + candidates.size());
        }
        List<ReceiptAwareEventExecutor> receiptExecutors =
                receiptExecutor.orderedStream().toList();
        return new DefaultOutboxChannelPublisher(
                eventDispatcher,
                candidates.isEmpty() ? null : candidates.getFirst(),
                receiptExecutors.size() == 1 ? receiptExecutors.getFirst() : null);
    }

    /**
     * 配置 JPA 事件补偿器
     */
    @Bean
    @ConditionalOnMissingBean(EventCompensator.class)
    public JpaEventCompensator jpaEventCompensator(
            OutboxFindNextRetry findNextRetry,
            OutboxEventService eventService,
            OutboxDeliveryReader deliveryReader,
            OutboxChannelPublisher channelPublisher,
            WorkerIdGenerator workerIdGenerator,
            OutboxSchedulerProperties properties) {
        log.info("配置 JpaEventCompensator (leaseMs={})", properties.getLeaseMs());
        return new JpaEventCompensator(findNextRetry, eventService, deliveryReader, channelPublisher,
                workerIdGenerator, properties.getLeaseMs());
    }

    /**
     * 配置补偿调度器
     * <p>
     * 仅在启用调度器且存在分布式锁实现时才配置
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(DistributedLock.class)
    @ConditionalOnProperty(prefix = "orion.outbox.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
    public CompensationScheduler compensationScheduler(
            EventCompensator eventCompensator,
            DistributedLock distributedLock,
            OutboxSchedulerProperties properties) {
        log.info("配置 CompensationScheduler - 启用定时补偿任务");
        return new CompensationScheduler(eventCompensator, distributedLock, properties);
    }

    /**
     * 配置 Outbox 运维入口（手工恢复 PROCESSING 行）
     */
    @Bean
    @ConditionalOnMissingBean
    public OutboxAdmin outboxAdmin(OutboxEventService outboxEventService) {
        log.info("配置 OutboxAdmin - 暴露 recover(workerId) 运维接口");
        return new OutboxAdmin(outboxEventService);
    }

    /**
     * P0-4: 配置 WorkerIdGenerator（默认 ${HOSTNAME}#${UUID}，JVM 单例）
     */
    @Bean
    @ConditionalOnMissingBean
    public WorkerIdGenerator workerIdGenerator() {
        WorkerIdGenerator generator = new DefaultWorkerIdGenerator();
        log.info("配置 WorkerIdGenerator: workerId={}, hostname={}",
                generator.currentWorkerId(), generator.currentHostname());
        return generator;
    }

    /**
     * P0-4: 配置启动期回放 + 退出期标记 —— @EventListener(ApplicationReadyEvent) 维护 worker_registry
     * <p>
     * P1 重构后：使用 ApplicationReadyEvent + 显式 TransactionTemplate，回避 @PostConstruct 的事务边界陷阱；
     * 回放完成后立即触发 compensate，让 PROCESSING 残留行在 5s 内重新发布。
     * <p>
     * 不使用 @ConditionalOnBean —— 同一 AutoConfig 类内的 bean 顺序在 conditional 评估时不可靠
     * (Spring 已知行为)；构造参数注入会在依赖缺失时直接报错。
     */
    @Bean
    @ConditionalOnMissingBean
    public CompensationStartupRecovery compensationStartupRecovery(
            WorkerIdGenerator workerIdGenerator,
            WorkerRegistryRepository workerRegistryRepository,
            OutboxEventService outboxEventService,
            EventCompensator eventCompensator,
            OutboxSchedulerProperties properties,
            org.springframework.transaction.PlatformTransactionManager transactionManager) {
        log.info("配置 CompensationStartupRecovery - ApplicationReadyEvent 触发回放 + 立即 compensate");
        return new CompensationStartupRecovery(
                workerIdGenerator,
                workerRegistryRepository,
                outboxEventService,
                eventCompensator,
                properties,
                transactionManager);
    }
}
