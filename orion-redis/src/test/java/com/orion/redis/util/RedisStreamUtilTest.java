package com.orion.redis.util;

import com.orion.redis.bus.RedisStreamOps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RedisStreamUtil 测试类
 *
 * <p>使用Testcontainers启动Redis容器进行集成测试
 *
 * @author Orion Framework Team
 */
@SpringBootTest
@Testcontainers
class RedisStreamUtilTest {

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Autowired
    private StringRedisTemplate redisTemplate;

    private static final String TEST_STREAM = "test:stream:orders";
    private static final String TEST_GROUP = "test:group:order-service";
    private static final String TEST_CONSUMER = "consumer-1";

    @BeforeEach
    void setUp() {
        // 清理测试数据
        redisTemplate.delete(TEST_STREAM);
    }

    @Test
    void testEnsureConsumerGroup_shouldCreateNewGroup() {
        // When
        boolean created = RedisStreamOps.ensureConsumerGroupFromLatest(
                redisTemplate, TEST_STREAM, TEST_GROUP);

        // Then
        assertThat(created).isTrue();
        assertThat(RedisStreamOps.streamExists(redisTemplate, TEST_STREAM)).isTrue();
        assertThat(RedisStreamOps.getConsumerGroupCount(redisTemplate, TEST_STREAM)).isEqualTo(1);
    }

    @Test
    void testEnsureConsumerGroup_shouldBeIdempotent() {
        // Given
        RedisStreamOps.ensureConsumerGroupFromLatest(redisTemplate, TEST_STREAM, TEST_GROUP);

        // When - 第二次创建
        boolean created = RedisStreamOps.ensureConsumerGroupFromLatest(
                redisTemplate, TEST_STREAM, TEST_GROUP);

        // Then - 应该返回false，表示已存在
        assertThat(created).isFalse();
        assertThat(RedisStreamOps.getConsumerGroupCount(redisTemplate, TEST_STREAM)).isEqualTo(1);
    }

    @Test
    void testSendMessage_shouldAddMessageToStream() {
        // Given
        Map<String, String> message = Map.of(
                "orderId", "ORDER-123",
                "userId", "USER-456",
                "amount", "99.99"
        );

        // When
        RecordId recordId = RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, message);

        // Then
        assertThat(recordId).isNotNull();
        assertThat(RedisStreamOps.getStreamLength(redisTemplate, TEST_STREAM)).isEqualTo(1L);
    }

    @Test
    void testSendSimpleMessage_shouldWork() {
        // When
        RecordId recordId = RedisStreamOps.sendSimpleMessage(
                redisTemplate, TEST_STREAM, "{\"orderId\":\"ORDER-123\"}");

        // Then
        assertThat(recordId).isNotNull();
        assertThat(RedisStreamOps.getStreamLength(redisTemplate, TEST_STREAM)).isEqualTo(1L);
    }

    @Test
    void testReadMessages_shouldReturnMessages() {
        // Given
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("key", "value1"));
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("key", "value2"));

        // When
        List<ObjectRecord<String, String>> messages = RedisStreamOps.readMessages(
                redisTemplate, TEST_STREAM, "0-0", 10);

        // Then
        assertThat(messages).hasSize(2);
    }

    @Test
    void testReadMessagesAsConsumer_shouldReturnNewMessages() {
        // Given
        RedisStreamOps.ensureConsumerGroupFromStart(redisTemplate, TEST_STREAM, TEST_GROUP);
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test"));

        // When
        List<ObjectRecord<String, String>> messages = RedisStreamOps.readMessagesAsConsumer(
                redisTemplate, TEST_STREAM, TEST_GROUP, TEST_CONSUMER, 10, Duration.ofSeconds(1));

        // Then
        assertThat(messages).hasSize(1);
    }

    @Test
    void testAcknowledgeMessages_shouldAckSuccessfully() {
        // Given
        RedisStreamOps.ensureConsumerGroupFromStart(redisTemplate, TEST_STREAM, TEST_GROUP);
        RecordId recordId = RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test"));
        RedisStreamOps.readMessagesAsConsumer(
                redisTemplate, TEST_STREAM, TEST_GROUP, TEST_CONSUMER, 10, Duration.ofSeconds(1));

        // When
        Long ackCount = RedisStreamOps.acknowledgeMessages(
                redisTemplate, TEST_STREAM, TEST_GROUP, recordId);

        // Then
        assertThat(ackCount).isEqualTo(1L);
    }

    @Test
    void testGetPendingSummary_shouldReturnCorrectInfo() {
        // Given
        RedisStreamOps.ensureConsumerGroupFromStart(redisTemplate, TEST_STREAM, TEST_GROUP);
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test1"));
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test2"));
        // 读取但不确认
        RedisStreamOps.readMessagesAsConsumer(
                redisTemplate, TEST_STREAM, TEST_GROUP, TEST_CONSUMER, 10, Duration.ofSeconds(1));

        // When
        PendingMessagesSummary summary = RedisStreamOps.getPendingSummary(
                redisTemplate, TEST_STREAM, TEST_GROUP);

        // Then
        assertThat(summary).isNotNull();
        assertThat(summary.getTotalPendingMessages()).isEqualTo(2L);
    }

    @Test
    void testDeleteConsumerGroup_shouldDeleteSuccessfully() {
        // Given
        RedisStreamOps.ensureConsumerGroupFromLatest(redisTemplate, TEST_STREAM, TEST_GROUP);

        // When
        Boolean deleted = RedisStreamOps.deleteConsumerGroup(redisTemplate, TEST_STREAM, TEST_GROUP);

        // Then
        assertThat(deleted).isTrue();
        assertThat(RedisStreamOps.getConsumerGroupCount(redisTemplate, TEST_STREAM)).isEqualTo(0);
    }

    @Test
    void testDeleteMessages_shouldRemoveMessages() {
        // Given
        RecordId id1 = RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test1"));
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test2"));

        // When
        Long deleted = RedisStreamOps.deleteMessages(redisTemplate, TEST_STREAM, id1);

        // Then
        assertThat(deleted).isEqualTo(1L);
        assertThat(RedisStreamOps.getStreamLength(redisTemplate, TEST_STREAM)).isEqualTo(1L);
    }

    @Test
    void testTrimStream_shouldLimitStreamLength() {
        // Given
        for (int i = 0; i < 10; i++) {
            RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("index", String.valueOf(i)));
        }

        // When
        Long trimmed = RedisStreamOps.trimStream(redisTemplate, TEST_STREAM, 5, true);

        // Then
        assertThat(trimmed).isGreaterThanOrEqualTo(5L);
        assertThat(RedisStreamOps.getStreamLength(redisTemplate, TEST_STREAM)).isLessThanOrEqualTo(5L);
    }

    @Test
    void testStreamExists_shouldReturnCorrectStatus() {
        // When - Stream不存在
        boolean existsBefore = RedisStreamOps.streamExists(redisTemplate, TEST_STREAM);

        // Then
        assertThat(existsBefore).isFalse();

        // When - 创建Stream后
        RedisStreamOps.sendMessage(redisTemplate, TEST_STREAM, Map.of("data", "test"));
        boolean existsAfter = RedisStreamOps.streamExists(redisTemplate, TEST_STREAM);

        // Then
        assertThat(existsAfter).isTrue();
    }
}