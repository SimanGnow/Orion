package com.orion.outbox.jpa.entity;

import com.orion.core.outbox.OutboxEventEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-4 followup [P1]：旧式 {@link OutboxEventEntity} 实现（仅实现 P2-4 之前的抽象方法，含 {@code getEventType()}）
 * 在新增元数据方法后仍<b>源码兼容</b>——新方法经 {@code default} 回退
 * （{@code getEventKind→getEventType} / {@code getEventTypeName→getEventClass} / {@code getSchemaVersion→1}），
 * 旧二进制实现调用新方法不触发 {@code AbstractMethodError}。
 *
 * <p>本测试类<b>能编译本身</b>即证明三个新方法非抽象（否则 {@code LegacyOutboxEventEntity} 缺实现编译失败）。</p>
 */
class OutboxEventEntityCompatTest {

    /** 模拟业务自定义的旧实现：只实现 P2-4 之前存在的抽象方法。 */
    static class LegacyOutboxEventEntity implements OutboxEventEntity {
        private EventState state = EventState.INIT;

        @Override
        public String getEventId() {
            return "evt-legacy";
        }

        @Override
        public String getEventClass() {
            return "com.acme.LegacyEvent";
        }

        @Override
        public String getEventData() {
            return "{}";
        }

        @Override
        public EventType getEventType() {
            return EventType.INTEGRATION;
        }

        @Override
        public EventState getState() {
            return state;
        }

        @Override
        public void setState(EventState state) {
            this.state = state;
        }

        @Override
        public Integer getRetryCount() {
            return 0;
        }

        @Override
        public boolean prepareForRetry() {
            return false;
        }

        @Override
        public void setErrorMessage(String errorMessage) {
        }
    }

    @Test
    void legacyImplGetsNewMetadataMethodsViaDefaults() {
        OutboxEventEntity legacy = new LegacyOutboxEventEntity();

        // getEventKind 默认委托 getEventType()
        assertThat(legacy.getEventKind()).isEqualTo(OutboxEventEntity.EventType.INTEGRATION);
        // getEventTypeName 默认回退 getEventClass()（FQCN）
        assertThat(legacy.getEventTypeName()).isEqualTo("com.acme.LegacyEvent");
        // getSchemaVersion 默认 1
        assertThat(legacy.getSchemaVersion()).isEqualTo(1);
    }
}
