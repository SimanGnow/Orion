package com.orion.core.event.integration;

import com.orion.core.event.DomainEvent;

/**
 * 集成事件转换器：领域事件 → 集成事件。
 *
 * <p><b>已废弃（P3-1a-3 / ADR-0002 §2.6）</b>：类型层级合并后（ADR-0004），领域事件与集成事件
 * 在 api 接口层已收敛为父子关系，转换器原职责「跨类型转换」语义弱化——阶段三 `ExternalContractFilter`
 * 降为可选，仅在外部 schema ≠ 内部 schema 时插入，且将基于 schema 映射而非 converter 接口实现。
 *
 * <p><b>现状</b>：本仓 0 实现（`orion-core` + `orion-spring-boot-starter-core` + 全 reactor 均无
 * `implements IntegrationEventConverter`）。保留装配以维持兼容期一个大版本；外部下游若有实现，
 * 迁移到 P3-3 统一发布模型后随 `ExternalContractFilter` 重新评估。
 *
 * @deprecated P3-1a-3 起废弃；阶段三 `ExternalContractFilter` 落地后随版本删除。
 */
@Deprecated
public interface IntegrationEventConverter<D extends DomainEvent, I extends IntegrationEvent> {
    /**
     * 转换领域事件为集成事件
     */
    I convert(D domainEvent);
}
