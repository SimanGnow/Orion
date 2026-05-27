package com.orion.redis.bus;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.kit.GsonKit;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.stream.RecordId;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * RedisEventBus 单元测试
 *
 * <p>测试 RedisEventBus 的事件发布功能，包括：
 * <ul>
 *   <li>成功发布事件</li>
 *   <li>事件序列化</li>
 *   <li>Stream Key 生成</li>
 *   <li>异常处理</li>
 * </ul>
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RedisEventBus 单元测试")
class RedisEventBusTest {

    @Mock
    private RedisStreamService redisStreamService;

    private RedisEventBus redisEventBus;

    @BeforeEach
    void setUp() {
        // P0-7 P2 followup: RedisEventBus 现需注入 RedisStreamProperties 共享 stream key 命名规则
        com.orion.redis.config.properties.RedisStreamProperties properties =
                new com.orion.redis.config.properties.RedisStreamProperties();
        redisEventBus = new RedisEventBus(redisStreamService, properties);
    }

    @Test
    @DisplayName("测试成功发布事件")
    void testPublish_shouldPublishEventSuccessfully() throws ExecutionException, InterruptedException {
        // Given: 准备测试事件数据
        TestIntegrationEvent event = new TestIntegrationEvent("test-data");
        TestIntegrationEventData eventData = new TestIntegrationEventData(
                "event-123",
                event,
                Instant.now()
        );

        RecordId mockRecordId = RecordId.of("1234567890-0");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenReturn(mockRecordId);

        // When: 发布事件
        CompletableFuture<String> result = redisEventBus.publish(eventData);

        // Then: 验证结果
        assertThat(result).isCompleted();
        assertThat(result.get()).isEqualTo("event-123");

        // 验证调用了 sendMessage 方法
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService, times(1))
                .sendMessage(keyCaptor.capture(), messageCaptor.capture());

        // 验证 Stream Key 格式（使用自动生成的 topic）
        String capturedKey = keyCaptor.getValue();
        assertThat(capturedKey).startsWith("event:stream:");

        // 验证消息内容可以反序列化
        String capturedMessage = messageCaptor.getValue();
        assertThat(capturedMessage).isNotNull();
        IntegrationEventData<?> deserializedEvent = GsonKit.fromJson(capturedMessage, IntegrationEventData.class);
        assertThat(deserializedEvent).isNotNull();
    }

    @Test
    @DisplayName("测试事件序列化包含所有必要字段")
    void testPublish_shouldSerializeEventWithAllFields() throws ExecutionException, InterruptedException {
        // Given: 准备测试事件数据
        TestIntegrationEvent event = new TestIntegrationEvent("order-123");
        Instant timestamp = Instant.now();
        TestIntegrationEventData eventData = new TestIntegrationEventData(
                "event-456",
                event,
                timestamp
        );

        RecordId mockRecordId = RecordId.of("1234567890-0");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenReturn(mockRecordId);

        // When: 发布事件
        CompletableFuture<String> result = redisEventBus.publish(eventData);

        // Then: 验证序列化的消息包含所有字段
        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService).sendMessage(anyString(), messageCaptor.capture());

        String serializedMessage = messageCaptor.getValue();
        assertThat(serializedMessage).contains("event-456");
        assertThat(serializedMessage).contains("order-123");

        // 验证返回的事件ID正确
        assertThat(result.get()).isEqualTo("event-456");
    }

    @Test
    @DisplayName("测试 Stream Key 根据 Topic 生成")
    void testPublish_shouldGenerateCorrectStreamKey() {
        // Given: 准备事件
        TestIntegrationEvent event1 = new TestIntegrationEvent("user-data");
        TestIntegrationEventData eventData1 = new TestIntegrationEventData("event-1", event1, Instant.now());

        TestIntegrationEvent event2 = new TestIntegrationEvent("payment-data");
        TestIntegrationEventData eventData2 = new TestIntegrationEventData("event-2", event2, Instant.now());

        RecordId mockRecordId = RecordId.of("1234567890-0");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenReturn(mockRecordId);

        // When: 发布事件
        redisEventBus.publish(eventData1);
        redisEventBus.publish(eventData2);

        // Then: 验证生成了 Stream Key（使用相同的topic，因为是同一个类）
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService, times(2))
                .sendMessage(keyCaptor.capture(), anyString());

        // 验证所有的 Stream Key 都使用了正确的前缀
        assertThat(keyCaptor.getAllValues())
                .allMatch(key -> key.startsWith("event:stream:"));
    }

    @Test
    @DisplayName("测试发布事件时发生异常")
    void testPublish_shouldReturnFailedFutureWhenExceptionOccurs() {
        // Given: 模拟 sendMessage 抛出异常
        TestIntegrationEvent event = new TestIntegrationEvent("test-data");
        TestIntegrationEventData eventData = new TestIntegrationEventData("event-123", event, Instant.now());

        RuntimeException expectedException = new RuntimeException("Redis connection failed");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenThrow(expectedException);

        // When: 发布事件
        CompletableFuture<String> result = redisEventBus.publish(eventData);

        // Then: 验证返回失败的 Future
        assertThat(result).isCompletedExceptionally();
        assertThatThrownBy(result::get)
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(RuntimeException.class)
                .hasMessageContaining("Redis connection failed");
    }

    @Test
    @DisplayName("测试序列化异常时返回失败的 Future")
    void testPublish_shouldReturnFailedFutureWhenSerializationFails() {
        // Given: 准备一个会导致序列化失败的事件（这里用 null payload 模拟）
        TestIntegrationEventData eventData = new TestIntegrationEventData(
                "event-123",
                null,  // null payload 可能导致序列化问题
                Instant.now()
        );

        // When & Then: 发布事件应该捕获异常并返回失败的 Future
        CompletableFuture<String> result = redisEventBus.publish(eventData);

        // 验证返回的是失败的 Future
        assertThat(result).isCompletedExceptionally();
    }

    @Test
    @DisplayName("测试并发发布多个事件")
    void testPublish_shouldHandleConcurrentPublishing() throws ExecutionException, InterruptedException {
        // Given: 准备多个事件
        RecordId mockRecordId = RecordId.of("1234567890-0");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenReturn(mockRecordId);

        // When: 并发发布多个事件
        CompletableFuture<String> future1 = redisEventBus.publish(
                new TestIntegrationEventData("event-1", new TestIntegrationEvent("data-1"), Instant.now())
        );
        CompletableFuture<String> future2 = redisEventBus.publish(
                new TestIntegrationEventData("event-2", new TestIntegrationEvent("data-2"), Instant.now())
        );
        CompletableFuture<String> future3 = redisEventBus.publish(
                new TestIntegrationEventData("event-3", new TestIntegrationEvent("data-3"), Instant.now())
        );

        // Then: 验证所有事件都成功发布
        assertThat(future1.get()).isEqualTo("event-1");
        assertThat(future2.get()).isEqualTo("event-2");
        assertThat(future3.get()).isEqualTo("event-3");

        // 验证 sendMessage 被调用了 3 次
        verify(redisStreamService, times(3)).sendMessage(anyString(), anyString());
    }

    @Test
    @DisplayName("测试 Stream Key 前缀正确")
    void testPublish_shouldUseCorrectStreamKeyPrefix() {
        // Given
        TestIntegrationEvent event = new TestIntegrationEvent("data");
        TestIntegrationEventData eventData = new TestIntegrationEventData("event-1", event, Instant.now());

        RecordId mockRecordId = RecordId.of("1234567890-0");
        when(redisStreamService.sendMessage(anyString(), anyString()))
                .thenReturn(mockRecordId);

        // When
        redisEventBus.publish(eventData);

        // Then: 验证使用了正确的前缀 "event:stream:"
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService).sendMessage(keyCaptor.capture(), anyString());

        String streamKey = keyCaptor.getValue();
        assertThat(streamKey).startsWith("event:stream:");
    }

    // ==================== 测试辅助类 ====================

    /**
     * 测试用的集成事件实现
     */
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    static class TestIntegrationEvent extends IntegrationEvent {
        private String data;
    }

    /**
     * 测试用的集成事件数据实现
     */
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    static class TestIntegrationEventData implements IntegrationEventData<TestIntegrationEvent> {
        private String eventId;
        private TestIntegrationEvent payload;
        private Instant timestamp;

        @Override
        public String getTopic() {
            return payload != null ? payload.getTopic() : null;
        }

        @Override
        public Class<TestIntegrationEvent> getType() {
            return TestIntegrationEvent.class;
        }
    }
}