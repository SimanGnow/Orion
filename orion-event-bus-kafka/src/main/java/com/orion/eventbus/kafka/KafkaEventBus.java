package com.orion.eventbus.kafka;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import com.orion.event.core.integration.DefaultTopicResolver;
import com.orion.event.core.integration.TopicResolver;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Kafka 集成事件总线发布器（2.1-K2 发布路径，1:1 镜像 {@code com.orion.eventbus.redis.RedisEventBus}）。
 *
 * <p>发布流程：{@link EventJsonCodec#encode} 序列化 -> {@link #resolveTopic} 经 {@link TopicResolver}
 * 惰性解析（{@code ObjectProvider} 惰性兜底，复刻 redis 避免 {@code @AutoConfigureBefore} 抢占 starter-core 装饰 resolver）
 * -> {@link #resolvePartitionKey}（{@code arId}->回退 {@code event_id}，Kafka 同分区保序前提）-> {@link #buildVersionedHeaders}
 * （{@code @RegisteredEvent} 事件写 {@code eventType}/{@code schemaVersion} 到 Kafka record header）
 * -> {@link KafkaTemplate#send} -> {@link SendResult} 的 {@link RecordMetadata} 映射为返回 id。
 *
 * <p><b>Kafka vs Redis 版本化元数据差异</b>（ADR-0005 §2.6）：redis 把 {@code eventType}/{@code schemaVersion}
 * 注入 JSON envelope 根；Kafka 写入 <b>record header</b>（Kafka 原生元数据载体）。K3 deserializer 读 header 走
 * versioned 升级分支（{@code header 含 eventType/schemaVersion}）、无 header 走 legacy 分支不升级。两者 codec.encode
 * 输出字节等价（同 {@link com.orion.eventbus.kafka.codec.GsonEventJsonCodec}，验收⑤），元数据附着层不同。
 *
 * <p>构造器兼容红线（§8 #17 精神）：保留无 resolver-provider 的 3 参构造器委托空 provider。
 *
 * <p>orion-core 依赖口径同 redis（ADR-0005 §2.7：{@code IntegrationEventHandlerInvoker} 下转 {@code core.IntegrationEvent}，
 * 既有泄漏点；本发布路径不经 invoker，仅消费路径 K3 经由）。
 */
@Slf4j
public class KafkaEventBus implements IntegrationEventBus, EventBusImplementation {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final KafkaEventBusProperties properties;
    private final EventJsonCodec codec;
    private final ObjectProvider<TopicResolver> topicResolverProvider;

    /**
     * 保留旧 3 参构造器：零破坏 public 签名（§8 #17）。内部持空 provider，publish 时
     * {@code getIfAvailable} 取不到 bean -> 惰性 {@code new DefaultTopicResolver()}。
     */
    public KafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
                         KafkaEventBusProperties properties,
                         EventJsonCodec codec) {
        this(kafkaTemplate, properties, codec, null);
    }

    /**
     * 新构造器：auto-config 用本签名装配 {@link TopicResolver} provider。
     */
    public KafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
                         KafkaEventBusProperties properties,
                         EventJsonCodec codec,
                         ObjectProvider<TopicResolver> topicResolverProvider) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.codec = codec;
        this.topicResolverProvider = topicResolverProvider;
    }

    @Override
    public String type() {
        return "kafka";
    }

    @Override
    public void publish(OutboxDelivery delivery) {
        PublishedEventEnvelope<?> envelope = PublishedEventEnvelope.from(delivery, type());
        String payload = codec.encode(envelope);
        String topic = properties.buildTopic(envelope.topic());
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, envelope.partitionKey(), payload);
        try {
            kafkaTemplate.send(record).get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for Kafka broker acknowledgement", exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Kafka broker acknowledgement failed", cause);
        }
    }

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        try {
            String payload = codec.encode(event);
            String topic = properties.buildTopic(resolveTopic(event));
            String partitionKey = resolvePartitionKey(event);
            Headers headers = buildVersionedHeaders(event);
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, null, partitionKey, payload, headers);
            CompletableFuture<SendResult<String, String>> sendFuture = kafkaTemplate.send(record);
            // SendResult -> recordMetadata 的 topic-partition-offset 映射为返回 id（broker 回执）。
            return sendFuture.thenApply(sr -> {
                RecordMetadata md = sr.getRecordMetadata();
                return md.topic() + "-" + md.partition() + "-" + md.offset();
            });
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /**
     * 版本化元数据 -> Kafka record header（镜像 redis versioned 分支<b>语义</b>：{@code @RegisteredEvent} 事件
     * 写 {@code eventType}/{@code schemaVersion}；未注解事件无 header 走 legacy）。Kafka 用 header 而非 JSON envelope
     * （ADR-0005 §2.6）；K3 deserializer 读 header 走升级分支。
     */
    private Headers buildVersionedHeaders(IntegrationEventData<?> event) {
        Headers headers = new RecordHeaders();
        if (event == null || event.getPayload() == null) {
            return headers;
        }
        RegisteredEvent meta = event.getPayload().getClass().getAnnotation(RegisteredEvent.class);
        if (meta != null) {
            headers.add("eventType", meta.type().getBytes(StandardCharsets.UTF_8));
            headers.add("schemaVersion", Integer.toString(meta.version()).getBytes(StandardCharsets.UTF_8));
        }
        return headers;
    }

    /**
     * partitionKey = {@code arId} -> 回退 {@code event_id}（对齐 P2-6 / P3-2a +
     * {@code MetadataResolver.derivePartitionKey} 口径）。
     * <p>arId 判定用 {@code !isBlank()}（非 {@code isEmpty()}）--空白 arId（"   "）回退 event_id，与
     * {@code MetadataResolver} 一致（2.1-K2 review P2）；partitionKey 非 null 是 Kafka 同分区保序 / 状态机正确性前提。
     * arId 与 event_id 均空白时 fail-fast（抛异常，publish 捕获转 failedFuture），避免 Kafka key 静默变 null 破坏保序。
     */
    private String resolvePartitionKey(IntegrationEventData<?> event) {
        String arId = event.getPayload().getArId();
        if (arId != null && !arId.isBlank()) {
            return arId;
        }
        String eventId = event.getEventId();
        if (eventId == null || eventId.isBlank()) {
            // partitionKey 非 null 是 Kafka 同分区保序 / 状态机正确性前提（2.1-K2 / P2-6 口径）；
            // arId 与 event_id 均空白时 fail-fast（publish 捕获转 failedFuture），避免 Kafka key 静默变 null 破坏保序。
            throw new IllegalStateException(
                    "Kafka partitionKey 无法解析：arId 与 event_id 均为空白--partitionKey 非 null 是同分区保序前提"
                            + "（2.1-K2 / P2-6 口径）");
        }
        return eventId;
    }

    /**
     * P3-1b + P3-2a topic 解析：<b>1:1 镜像 {@code RedisEventBus.resolveTopic}</b>（同 {@link TopicResolver} 惰性兜底
     * + {@code @Published} 红线），仅 buildStreamKey/buildTopic 在调用方区分。
     *
     * <p>优先 {@link TopicResolver}，未命中回退 {@code payload.getTopic()}。{@code @Published} 事件不回退
     * {@code @Subscribe}/类名：{@code delivery≠LOCAL} + topic 空白 -> fail-fast；{@code delivery=LOCAL} + topic 空白
     * -> 回退 {@code getTopic()}（LOCAL 事件不发 Kafka，silent fallback 无害）。无 {@code @Published} 时
     * resolver 未命中才回退 {@code getTopic()}。
     *
     * <p>类名兜底由 {@code getTopic()} 负责（{@link DefaultTopicResolver} 不做类名推断，event-core enforcer 禁 guava/commons-lang3）。
     * 与 redis 对拍（验收②）：两 resolver 路径等价，K6 dual-path 对拍固化。
     * 选中的自定义 resolver 返回非 {@code null} 且非空字符串时始终接管 topic；纯空白字符串按既有
     * {@code !isEmpty()} 语义原样保留。
     */
    @SuppressWarnings("unchecked")
    private String resolveTopic(IntegrationEventData<?> event) {
        if (event == null || event.getPayload() == null) {
            return null;
        }
        TopicResolver resolver = topicResolverProvider != null ? topicResolverProvider.getIfAvailable() : null;
        if (resolver == null) {
            resolver = new DefaultTopicResolver();
        }
        Class<?> payloadClass = event.getPayload().getClass();

        // P3-2a 红线：@Published 事件不回退 @Subscribe/类名--resolver 对 @Published 事件只返回 @Published.topic 或 null
        Published published = payloadClass.getAnnotation(Published.class);
        if (published != null) {
            String resolved = null;
            if (IntegrationEvent.class.isAssignableFrom(payloadClass)) {
                resolved = resolver.resolveTopic((Class<? extends IntegrationEvent>) payloadClass);
            }
            if (resolved != null && !resolved.isEmpty()) {
                return resolved;
            }
            // @Published 事件 topic 空白：delivery≠LOCAL -> fail-fast；delivery=LOCAL -> 回退 getTopic()（LOCAL 不发 Kafka）
            if (published.delivery() != Delivery.LOCAL) {
                throw new IllegalStateException(
                        "@Published(delivery=" + published.delivery() + ") 事件 [" + payloadClass.getName()
                                + "] 缺失 topic--跨进程发布必显式 @Published.topic，不回退 @Subscribe/类名"
                                + "（ADR-0003 §2.2 + 10 §7.4.2 红线；P3-2b 补启动扫描兜底）");
            }
            // delivery=LOCAL：LOCAL 事件被发到 Kafka bus 是异常用法，回退 getTopic() 不 silent 发到错误 topic
            return event.getPayload().getTopic();
        }

        // 非 @Published 事件：resolver -> getTopic() fallback
        String resolved = null;
        if (IntegrationEvent.class.isAssignableFrom(payloadClass)) {
            resolved = resolver.resolveTopic((Class<? extends IntegrationEvent>) payloadClass);
        }
        if (resolved != null && !resolved.isEmpty()) {
            return resolved;
        }
        return event.getPayload().getTopic();
    }
}
