package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.example.domain.event.OrderCreatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-1a-1 特征化测试 · 站点 #1（[`DomainProjectionRegistrar:49`](../../../../../orion-spring/src/main/java/com/orion/spring/event/domain/DomainProjectionRegistrar.java)）。
 *
 * <p>P3-1a-2 已落地：{@code api.IntegrationEvent extends DomainEvent} 接口层级合并生效，
 * 本测试断言已更新为「合并后预期分类」（[P3-1a-1 审计文档](../../../../../../doc/project-refactor-plan/acceptance/p3-1a-1-routing-audit.md)
 * 「合并后预期分类表」）。N1 收口由 {@code DomainProjectionRegistrar} 加
 * {@code IntegrationEvent.class.isAssignableFrom(paramType)} 优先排除（站点 #1 改动），
 * 本测试只覆盖<b>类型分类判定</b>（{@code isAssignableFrom} 反射），N1 实际收口由
 * {@link com.orion.it.event.DomainProjectionRegistrarMergeRegressionTest} 专项回归覆盖。
 *
 * <p>合并后分类基线：
 * <ul>
 *   <li>① {@code DomainEvent.class.isAssignableFrom(OrderCreatedEvent.class)} = {@code true}（领域事件子类，不变）</li>
 *   <li>② {@code DomainEvent.class.isAssignableFrom(PublishedDistributedEvent.class)} = {@code true}（接口层级合并生效，IntegrationEvent 子类 IS-A DomainEvent）</li>
 *   <li>③ {@code DomainEvent.class.isAssignableFrom(IntegrationEvent.class)} = {@code true}（api 接口层级已合并）</li>
 *   <li>④ {@code IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class)} = {@code true}（不变，站点 #4/#5 判定）</li>
 *   <li>⑤ {@code IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class)} = {@code false}（不变，领域事件不发 Redis stream）</li>
 * </ul>
 *
 * @see com.orion.spring.event.domain.DomainProjectionRegistrar
 */
@DisplayName("P3-1a-1 #1 DomainProjectionRegistrar 类型分类（合并后基线）")
class DomainProjectionRegistrarClassificationTest {

    @Test
    @DisplayName("① DomainEvent 子类（OrderCreatedEvent）→ isAssignableFrom(DomainEvent)=true，会被注册为领域投影")
    void domainEventSubclassIsAssignableFromDomainEvent() {
        // 站点 #1 的判定：DomainEvent.class.isAssignableFrom(paramType)
        assertThat(DomainEvent.class.isAssignableFrom(OrderCreatedEvent.class))
                .as("DomainEvent 子类 IS-A DomainEvent → 注册为领域投影（合并前后均成立）")
                .isTrue();
    }

    @Test
    @DisplayName("② IntegrationEvent 子类（PublishedDistributedEvent）→ isAssignableFrom(DomainEvent)=true（接口层级合并生效）")
    void integrationEventSubclassIsAssignableFromDomainEventAfterMerge() {
        // P3-1a-2 合并后：IntegrationEvent IS-A DomainEvent → 类型分类变 true
        // 站点 #1 N1 收口由 DomainProjectionRegistrar 加排除（不在本测试范围），本测试只钉类型分类
        assertThat(DomainEvent.class.isAssignableFrom(PublishedDistributedEvent.class))
                .as("合并后：IntegrationEvent 子类 IS-A DomainEvent（接口层级合并生效）")
                .isTrue();
    }

    @Test
    @DisplayName("③ api.IntegrationEvent IS-A api.DomainEvent（接口层级合并生效）")
    void apiIntegrationEventIsAssignableToApiDomainEventAfterMerge() {
        assertThat(DomainEvent.class.isAssignableFrom(IntegrationEvent.class))
                .as("合并后：api.IntegrationEvent IS-A api.DomainEvent（接口层级已合并）")
                .isTrue();
    }

    @Test
    @DisplayName("④ IntegrationEvent 子类仍 IS-A IntegrationEvent（合并后不变，#4/#5 站点判定）")
    void integrationEventSubclassIsAssignableFromIntegrationEvent() {
        assertThat(IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class))
                .as("IntegrationEvent 子类 IS-A IntegrationEvent（合并前后均成立）")
                .isTrue();
    }

    @Test
    @DisplayName("⑤ DomainEvent 子类 NOT IS-A IntegrationEvent（合并后不变：领域事件不发 Redis stream）")
    void domainEventSubclassIsNotIntegrationEvent() {
        assertThat(IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class))
                .as("DomainEvent 子类 NOT IS-A IntegrationEvent（合并前后均成立）")
                .isFalse();
    }
}
