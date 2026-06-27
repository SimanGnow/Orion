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
 * <p>钉死 sibling 态下 {@code DomainProjectionRegistrar} 的分类行为——
 * 仅注册 {@link DomainEvent} 子类型为领域投影，{@link IntegrationEvent} 子类型<b>不</b>被纳入。
 *
 * <p>合并后预期（P3-1a-2 验证）：{@code IntegrationEvent IS-A DomainEvent} 致
 * {@code DomainEvent.class.isAssignableFrom(IntegrationEvent子类)} 变 {@code true} →
 * 集成事件被误纳入领域投影（N1）。P3-1a-2 在 {@code DomainProjectionRegistrar:49} 加
 * {@code && !IntegrationEvent.class.isAssignableFrom(paramType)} 排除，本测试相应加 N1 回归用例。
 *
 * <p>本测试<b>不改产品码</b>，仅反射判定 sibling 态分类，作为 P3-1a-2 合并的绿线基线。
 *
 * @see com.orion.spring.event.domain.DomainProjectionRegistrar
 */
@DisplayName("P3-1a-1 #1 DomainProjectionRegistrar sibling-态分类（钉死合并前行为）")
class DomainProjectionRegistrarClassificationTest {

    @Test
    @DisplayName("① DomainEvent 子类（OrderCreatedEvent）→ isAssignableFrom(DomainEvent)=true，会被注册为领域投影")
    void domainEventSubclassIsAssignableFromDomainEvent() {
        // 站点 #1 的判定：DomainEvent.class.isAssignableFrom(paramType)
        assertThat(DomainEvent.class.isAssignableFrom(OrderCreatedEvent.class))
                .as("sibling 态：DomainEvent 子类 IS-A DomainEvent → 注册为领域投影")
                .isTrue();
    }

    @Test
    @DisplayName("② IntegrationEvent 子类（PublishedDistributedEvent）→ isAssignableFrom(DomainEvent)=false，sibling 态不被注册为领域投影")
    void integrationEventSubclassIsNotAssignableFromDomainEventInSiblingState() {
        // 站点 #1 的判定（sibling 态）：IntegrationEvent 不是 DomainEvent 的子类型
        assertThat(DomainEvent.class.isAssignableFrom(PublishedDistributedEvent.class))
                .as("sibling 态：IntegrationEvent 子类 NOT IS-A DomainEvent → 不被注册为领域投影（关键钉死）")
                .isFalse();
    }

    @Test
    @DisplayName("③ sibling 态：IntegrationEvent NOT IS-A DomainEvent（合并后此断言会变红，触发 P3-1a-2 N1 收口）")
    void siblingStateIntegrationEventIsNotDomainEvent() {
        assertThat(DomainEvent.class.isAssignableFrom(IntegrationEvent.class))
                .as("sibling 态：api.IntegrationEvent NOT IS-A api.DomainEvent")
                .isFalse();
    }

    @Test
    @DisplayName("④ IntegrationEvent 子类仍 IS-A IntegrationEvent（合并后不变，#4 站点判定）")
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
