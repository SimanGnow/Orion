package com.orion.redis.config;

import com.orion.core.event.integration.IntegrationEventTopicProvider;
import com.orion.redis.bus.RedisStreamListener;
import com.orion.redis.bus.RedisStreamService;
import com.orion.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * RedisStreamConsumerAutoConfig 单元测试
 *
 * <p>测试 Redis Stream 消费者自动配置功能，包括：
 * <ul>
 *   <li>ListenerContainer 的创建和配置</li>
 *   <li>多个 Topic 的消费者注册</li>
 *   <li>Stream Key、ConsumerGroup、ConsumerName 的正确生成</li>
 *   <li>容器启动和配置参数验证</li>
 * </ul>
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RedisStreamConsumerAutoConfig 单元测试")
class RedisStreamConsumerAutoConfigTest {

    @Mock
    private RedisConnectionFactory redisConnectionFactory;

    @Mock
    private IntegrationEventTopicProvider topicProvider;

    @Mock
    private RedisStreamListener redisStreamListener;

    @Mock
    private RedisStreamService redisStreamService;

    private RedisStreamProperties properties;

    private RedisStreamConsumerAutoConfig config;

    @BeforeEach
    void setUp() {
        properties = new RedisStreamProperties();
        properties.setConsumerGroup("test-service");
        properties.setStreamKeyPrefix("event:stream:");
        properties.setConsumerGroupPrefix("consumer:group:");
        properties.setBatchSize(10);
        properties.setPollTimeoutSeconds(1);

        config = new RedisStreamConsumerAutoConfig(properties);
    }

    @Test
    @DisplayName("测试成功创建 ListenerContainer 并注册单个 Topic")
    void testListenerContainer_shouldCreateSuccessfully_withSingleTopic() {
        // Given: 准备单个 Topic
        when(topicProvider.getTopics()).thenReturn(Set.of("order.created"));

        // When: 创建 ListenerContainer
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                config.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证容器创建成功
        assertThat(container).isNotNull();

        // 验证调用了 streamBindingGroup
        String expectedStreamKey = "event:stream:order.created";
        String expectedConsumerGroup = "consumer:group:test-service";
        verify(redisStreamService, times(1))
                .streamBindingGroup(expectedStreamKey, expectedConsumerGroup);
    }

    @Test
    @DisplayName("测试创建 ListenerContainer 并注册多个 Topic")
    void testListenerContainer_shouldCreateSuccessfully_withMultipleTopics() {
        // Given: 准备多个 Topics
        Set<String> topics = Set.of("order.created", "order.updated", "payment.completed");
        when(topicProvider.getTopics()).thenReturn(topics);

        // When: 创建 ListenerContainer
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                config.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证容器创建成功
        assertThat(container).isNotNull();

        // 验证为每个 Topic 都调用了 streamBindingGroup
        ArgumentCaptor<String> streamKeyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> consumerGroupCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService, times(3))
                .streamBindingGroup(streamKeyCaptor.capture(), consumerGroupCaptor.capture());

        // 验证 Stream Keys
        List<String> capturedStreamKeys = streamKeyCaptor.getAllValues();
        assertThat(capturedStreamKeys).containsExactlyInAnyOrder(
                "event:stream:order.created",
                "event:stream:order.updated",
                "event:stream:payment.completed"
        );

        // 验证 Consumer Groups 都相同
        List<String> capturedConsumerGroups = consumerGroupCaptor.getAllValues();
        assertThat(capturedConsumerGroups).allMatch(group -> group.equals("consumer:group:test-service"));
    }

    @Test
    @DisplayName("测试使用默认配置创建 ListenerContainer")
    void testListenerContainer_shouldUseDefaultProperties() {
        // Given: 使用默认属性
        RedisStreamProperties defaultProperties = new RedisStreamProperties();
        RedisStreamConsumerAutoConfig defaultConfig = new RedisStreamConsumerAutoConfig(defaultProperties);

        when(topicProvider.getTopics()).thenReturn(Set.of("test.topic"));

        // When: 创建 ListenerContainer
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                defaultConfig.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证使用默认值
        assertThat(container).isNotNull();

        // 验证使用默认的消费者组
        ArgumentCaptor<String> consumerGroupCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService).streamBindingGroup(anyString(), consumerGroupCaptor.capture());

        String capturedConsumerGroup = consumerGroupCaptor.getValue();
        assertThat(capturedConsumerGroup).isEqualTo("consumer:group:default-service");
    }

    @Test
    @DisplayName("测试 Stream Key 生成规则")
    void testListenerContainer_shouldGenerateCorrectStreamKeys() {
        // Given
        properties.setStreamKeyPrefix("custom:prefix:");
        RedisStreamConsumerAutoConfig customConfig = new RedisStreamConsumerAutoConfig(properties);

        when(topicProvider.getTopics()).thenReturn(Set.of("topic1", "topic2"));

        // When
        customConfig.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证 Stream Key 使用自定义前缀
        ArgumentCaptor<String> streamKeyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService, times(2))
                .streamBindingGroup(streamKeyCaptor.capture(), anyString());

        List<String> capturedStreamKeys = streamKeyCaptor.getAllValues();
        assertThat(capturedStreamKeys).containsExactlyInAnyOrder(
                "custom:prefix:topic1",
                "custom:prefix:topic2"
        );
    }

    @Test
    @DisplayName("测试 Consumer Group 生成规则")
    void testListenerContainer_shouldGenerateCorrectConsumerGroup() {
        // Given
        properties.setConsumerGroup("my-application");
        properties.setConsumerGroupPrefix("app:consumer:");
        RedisStreamConsumerAutoConfig customConfig = new RedisStreamConsumerAutoConfig(properties);

        when(topicProvider.getTopics()).thenReturn(Set.of("test.topic"));

        // When
        customConfig.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证 Consumer Group 名称
        ArgumentCaptor<String> consumerGroupCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService).streamBindingGroup(anyString(), consumerGroupCaptor.capture());

        String capturedConsumerGroup = consumerGroupCaptor.getValue();
        assertThat(capturedConsumerGroup).isEqualTo("app:consumer:my-application");
    }

    @Test
    @DisplayName("测试空 Topic 列表")
    void testListenerContainer_shouldHandleEmptyTopicList() {
        // Given: 空 Topic 列表
        when(topicProvider.getTopics()).thenReturn(Set.of());

        // When: 创建 ListenerContainer
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                config.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 容器创建成功但没有注册任何消费者
        assertThat(container).isNotNull();
        verify(redisStreamService, never()).streamBindingGroup(anyString(), anyString());
    }

    @Test
    @DisplayName("测试批量大小配置")
    void testListenerContainer_shouldUseBatchSizeFromProperties() {
        // Given
        properties.setBatchSize(50);
        RedisStreamConsumerAutoConfig customConfig = new RedisStreamConsumerAutoConfig(properties);

        when(topicProvider.getTopics()).thenReturn(Set.of("test.topic"));

        // When
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                customConfig.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证容器创建成功（批量大小在容器内部配置，无法直接验证）
        assertThat(container).isNotNull();
    }

    @Test
    @DisplayName("测试轮询超时配置")
    void testListenerContainer_shouldUsePollTimeoutFromProperties() {
        // Given
        properties.setPollTimeoutSeconds(5);
        RedisStreamConsumerAutoConfig customConfig = new RedisStreamConsumerAutoConfig(properties);

        when(topicProvider.getTopics()).thenReturn(Set.of("test.topic"));

        // When
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                customConfig.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证容器创建成功（轮询超时在容器内部配置，无法直接验证）
        assertThat(container).isNotNull();
    }

    @Test
    @DisplayName("测试容器启动后状态")
    void testListenerContainer_shouldBeRunningAfterCreation() {
        // Given
        when(topicProvider.getTopics()).thenReturn(Set.of("test.topic"));

        // When
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                config.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证容器已启动
        assertThat(container).isNotNull();
        assertThat(container.isRunning()).isTrue();
    }

    @Test
    @DisplayName("测试特殊字符 Topic 名称")
    void testListenerContainer_shouldHandleSpecialCharactersInTopicName() {
        // Given: 包含特殊字符的 Topic
        Set<String> topics = Set.of(
                "order.created",
                "payment-completed",
                "user_registered",
                "notification:sent"
        );
        when(topicProvider.getTopics()).thenReturn(topics);

        // When
        StreamMessageListenerContainer<String, ObjectRecord<String, String>> container =
                config.listenerContainer(redisConnectionFactory, topicProvider, redisStreamListener, redisStreamService);

        // Then: 验证所有 Topic 都被正确处理
        assertThat(container).isNotNull();

        ArgumentCaptor<String> streamKeyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisStreamService, times(4))
                .streamBindingGroup(streamKeyCaptor.capture(), anyString());

        List<String> capturedStreamKeys = streamKeyCaptor.getAllValues();
        assertThat(capturedStreamKeys).containsExactlyInAnyOrder(
                "event:stream:order.created",
                "event:stream:payment-completed",
                "event:stream:user_registered",
                "event:stream:notification:sent"
        );
    }
}