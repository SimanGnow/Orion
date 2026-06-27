package com.orion.it.event;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.example.domain.event.OrderCreatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-1a-1 特征化测试 · 站点 #2/#3/#4/#5 + 4 处 {@code ...EventData} 包装路由。
 *
 * <p>钉死 sibling 态下类型敏感站点的分类行为。合并后预期：#2~#5 行为不变（判 core 层级 / IntegrationEvent 子类型），
 * 4 处包装路由零改动（包装类仍 sibling）。本测试<b>不改产品码</b>，仅反射判定，作为 P3-1a-2 合并的绿线基线。
 *
 * <p>站点对照（[09-P3-1a §2.2/§2.3](../../../../../doc/project-refactor-plan/09-execution-plan-p3-1a.md)）：
 * <ul>
 *   <li>#2 {@code TopicRegistry:135} — {@code core.IntegrationEvent.class.isAssignableFrom(clazz)}（判 core 层级）</li>
 *   <li>#3 {@code TopicRegistry:175} — 同 #2（{@code registerTopicClass()}）</li>
 *   <li>#4 {@code TopicRegistry:233} — {@code instance instanceof api.IntegrationEvent}（取 {@code getTopic()}）</li>
 *   <li>#5 {@code RedisEventBus:122/141} — {@code api.IntegrationEvent.class.isAssignableFrom(payloadClass)}（决定走 resolver）</li>
 *   <li>包装路由 ×4：{@code OutboxEvent:138} / {@code CompensationExecutor:118} /
 *       {@code EventPublisherListener:78} / {@code AsyncEventProcessingStrategy:64}
 *       — 判 {@code DomainEventData} / {@code IntegrationEventData} 包装类型</li>
 * </ul>
 *
 * @see com.orion.spring.event.integration.TopicRegistry
 * @see com.orion.eventbus.redis.RedisEventBus
 */
@DisplayName("P3-1a-1 #2~#5 + 4 包装路由 sibling-态分类（钉死合并前行为）")
class EventTypeRoutingCharacterizationTest {

    // ── 站点 #2/#3：TopicRegistry 判 core.IntegrationEvent 层级（合并 api 层级不改 core 继承 → 行为不变） ──

    @Nested
    @DisplayName("#2/#3 TopicRegistry core.IntegrationEvent.class.isAssignableFrom（判 core 层级）")
    class TopicRegistryCoreIntegrationEventCheck {

        @Test
        @DisplayName("① core.IntegrationEvent 子类（PublishedDistributedEvent）→ isAssignableFrom(core.IntegrationEvent)=true，写 topicToClass 映射")
        void coreIntegrationEventSubclassMatchesCoreCheck() {
            // 站点 #2/#3 的判定：core.IntegrationEvent.class.isAssignableFrom(clazz)
            assertThat(com.orion.core.event.integration.IntegrationEvent.class
                    .isAssignableFrom(PublishedDistributedEvent.class))
                    .as("core.IntegrationEvent 子类 IS-A core.IntegrationEvent → 写 topicToClass（合并前后不变）")
                    .isTrue();
        }

        @Test
        @DisplayName("② api.IntegrationEvent 接口本身 → isAssignableFrom(core.IntegrationEvent)=false（api 不是 core 子类型）")
        void apiIntegrationEventInterfaceNotMatchCoreCheck() {
            // 合并 api 层级不改 core 继承：api.IntegrationEvent 仍不是 core.IntegrationEvent
            assertThat(com.orion.core.event.integration.IntegrationEvent.class
                    .isAssignableFrom(IntegrationEvent.class))
                    .as("api.IntegrationEvent NOT IS-A core.IntegrationEvent（core sibling 维持，合并后不变）")
                    .isFalse();
        }

        @Test
        @DisplayName("③ DomainEvent 子类（OrderCreatedEvent）→ isAssignableFrom(core.IntegrationEvent)=false（不是集成事件）")
        void domainEventSubclassNotMatchCoreCheck() {
            assertThat(com.orion.core.event.integration.IntegrationEvent.class
                    .isAssignableFrom(OrderCreatedEvent.class))
                    .as("DomainEvent 子类 NOT IS-A core.IntegrationEvent（合并前后不变）")
                    .isFalse();
        }
    }

    // ── 站点 #4：TopicRegistry.extractTopicFromEventClass 判 api.IntegrationEvent 实例 ──

    @Nested
    @DisplayName("#4 TopicRegistry instanceof api.IntegrationEvent（取 getTopic()）")
    class TopicRegistryInstanceofApiIntegrationEvent {

        @Test
        @DisplayName("① PublishedDistributedEvent 实例 → instanceof api.IntegrationEvent=true，取 getTopic()")
        void integrationEventInstanceMatchesApiCheck() throws Exception {
            Object instance = PublishedDistributedEvent.class.getDeclaredConstructor().newInstance();
            // 站点 #4 的判定：instance instanceof api.IntegrationEvent
            assertThat(instance instanceof IntegrationEvent)
                    .as("IntegrationEvent 子类实例 instanceof api.IntegrationEvent（合并前后不变）")
                    .isTrue();
        }

        @Test
        @DisplayName("② OrderCreatedEvent 实例 → instanceof api.IntegrationEvent=false（领域事件不取 getTopic()）")
        void domainEventInstanceNotMatchApiCheck() throws Exception {
            Object instance = OrderCreatedEvent.class
                    .getDeclaredConstructor(String.class, String.class, java.math.BigDecimal.class)
                    .newInstance("o-1", "c-1", java.math.BigDecimal.TEN);
            assertThat(instance instanceof IntegrationEvent)
                    .as("DomainEvent 子类实例 NOT instanceof api.IntegrationEvent（合并前后不变）")
                    .isFalse();
        }
    }

    // ── 站点 #5：RedisEventBus.resolveTopic 判 api.IntegrationEvent.class.isAssignableFrom(payloadClass) ──

    @Nested
    @DisplayName("#5 RedisEventBus api.IntegrationEvent.class.isAssignableFrom(payloadClass)")
    class RedisEventBusApiIntegrationEventCheck {

        @Test
        @DisplayName("① IntegrationEvent 子类 payload → isAssignableFrom(api.IntegrationEvent)=true，走 resolver")
        void integrationEventPayloadMatchesApiCheck() {
            // 站点 #5 的判定：api.IntegrationEvent.class.isAssignableFrom(payloadClass)
            assertThat(IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class))
                    .as("IntegrationEvent 子类 IS-A api.IntegrationEvent → 走 resolver（合并前后不变）")
                    .isTrue();
        }

        @Test
        @DisplayName("② DomainEvent 子类 payload → isAssignableFrom(api.IntegrationEvent)=false（领域事件不进 Redis bus resolver 分支）")
        void domainEventPayloadNotMatchApiCheck() {
            assertThat(IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class))
                    .as("DomainEvent 子类 NOT IS-A api.IntegrationEvent（合并前后不变：领域事件本就不发 Redis stream）")
                    .isFalse();
        }
    }

    // ── 4 处 ...EventData 包装路由：包装类型仍 sibling，合并后零改动 ──

    @Nested
    @DisplayName("包装路由 ×4：DomainEventData / IntegrationEventData 包装类型 sibling（合并后零改动）")
    class EventDataWrapperRouting {

        @Test
        @DisplayName("① DomainEventData NOT IS-A IntegrationEventData（包装类 sibling，合并后不变）")
        void domainEventDataNotAssignableFromIntegrationEventData() {
            assertThat(IntegrationEventData.class.isAssignableFrom(DomainEventData.class))
                    .as("DomainEventData NOT IS-A IntegrationEventData（包装类型 sibling，合并 api 事件层级不改包装层级）")
                    .isFalse();
        }

        @Test
        @DisplayName("② IntegrationEventData NOT IS-A DomainEventData（包装类 sibling，合并后不变）")
        void integrationEventDataNotAssignableFromDomainEventData() {
            assertThat(DomainEventData.class.isAssignableFrom(IntegrationEventData.class))
                    .as("IntegrationEventData NOT IS-A DomainEventData（包装类型 sibling）")
                    .isFalse();
        }

        @Test
        @DisplayName("③ 4 处包装路由站点判定快照：instanceof DomainEventData / instanceof IntegrationEventData 互斥")
        void wrapperRoutingSitesClassificationSnapshot() {
            // 4 处站点（OutboxEvent:138 / CompensationExecutor:118 / EventPublisherListener:78 / AsyncEventProcessingStrategy:64）
            // 均以 instanceof DomainEventData<?> / instanceof IntegrationEventData<?> 互斥分流。
            // 关键不变量：两包装类型 sibling，任一实例至多命中其一（除非业务自造同时实现两接口的类——非本步骤关注）。
            // 此处用接口本身反射判定，钉死 sibling 关系；具体实例级行为由既有 IT（OutboxConcurrencyIT 等）回归覆盖。
            assertThat(DomainEventData.class.isAssignableFrom(IntegrationEventData.class))
                    .as("OutboxEvent/CompensationExecutor/EventPublisherListener/AsyncEventProcessingStrategy 包装路由：两包装类型 sibling")
                    .isFalse();
            assertThat(IntegrationEventData.class.isAssignableFrom(DomainEventData.class))
                    .as("反向亦不成立")
                    .isFalse();
        }
    }
}
