package com.orion.core.event.collector;

/**
 * 领域事件收集器接口
 *
 * <p>负责从聚合根收集领域事件，并在适当的时机进行持久化和发布。
 * 该接口定义在 {@code orion-core} 模块中，与具体实现解耦，
 * 使得持久化层（如 JPA）可以仅依赖核心抽象，而不依赖基础设施实现。</p>
 *
 * <p>实现类应该处理以下职责：</p>
 * <ul>
 *   <li>在事务内收集聚合根产生的领域事件</li>
 *   <li>管理事务同步，确保事件在事务提交前持久化</li>
 *   <li>触发事件的批量处理和发布</li>
 * </ul>
 *
 * <p>默认实现：{@code com.orion.infrastructure.event.DefaultDomainEventCollector}</p>
 *
 * @see com.orion.core.domain.AggregateRoot
 * @see com.orion.core.event.DomainEvent
 */
public interface DomainEventCollector {

    /**
     * 从实体中收集领域事件
     *
     * <p>如果传入的实体是聚合根 ({@link com.orion.core.domain.AggregateRoot})，
     * 则收集其产生的领域事件。对于非聚合根实体，此方法不执行任何操作。</p>
     *
     * <p>收集行为取决于是否存在活动事务：</p>
     * <ul>
     *   <li><b>有事务</b>：将事件添加到当前事务的事件桶，在事务提交前批量处理</li>
     *   <li><b>无事务</b>：立即在新事务中持久化并发布事件（会记录警告日志）</li>
     * </ul>
     *
     * @param entity 可能是聚合根的实体对象，允许为 null 或非聚合根类型
     */
    void collectFrom(Object entity);
}
