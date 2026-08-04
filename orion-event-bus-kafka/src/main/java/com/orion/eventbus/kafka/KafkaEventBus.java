package com.orion.eventbus.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import com.orion.event.transport.EventTransport;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;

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
 * <p>U4 后发布与消费适配器仅依赖 API/event-core 契约，不依赖事件实现基类。
 */
@Slf4j
public class KafkaEventBus implements EventTransport {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final KafkaEventBusProperties properties;
    private final EventJsonCodec codec;
    public KafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
                         KafkaEventBusProperties properties,
                         EventJsonCodec codec) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.codec = codec;
    }

    @Override
    public String transportTarget() {
        return "kafka";
    }

    @Override
    public void send(OutboxDelivery delivery) {
        PublishedEventEnvelope<?> envelope = PublishedEventEnvelope.from(delivery, transportTarget());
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

}
