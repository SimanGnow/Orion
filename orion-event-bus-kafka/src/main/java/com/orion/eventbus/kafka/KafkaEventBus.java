package com.orion.eventbus.kafka;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.IntegrationEventBus;

import java.util.concurrent.CompletableFuture;

/**
 * Kafka 集成事件总线发布器（2.1-K1 骨架存根）。
 *
 * <p>实现 {@link IntegrationEventBus} 端口（{@code com.orion.event.bus}，ADR-0005 §2 SPI 面），
 * 1:1 镜像 {@code com.orion.eventbus.redis.RedisEventBus} 结构。本任务（K1）仅落编译通过的空存根--
 * <b>不实现发布/消费逻辑</b>（见 09-execution-plan-2.1.md §3 K1 范围）：
 *
 * <ul>
 *   <li>K2：发布路径--{@code ObjectProvider<TopicResolver>} 惰性兜底 + {@code @RegisteredEvent} version
 *       header + {@code partitionKey}（{@code arId}->回退 {@code event_id}）保序 + {@code KafkaTemplate.send}。</li>
 *   <li>K3：消费容器 + deserializer + 幂等委托。</li>
 *   <li>K4：DLT 死信 topic + {@code DefaultErrorHandler} 恢复。</li>
 * </ul>
 *
 * <p>orion-core 依赖口径同 redis（ADR-0005 §2.7：{@code IntegrationEventHandlerInvoker} 将 payload 下转
 * {@code core.IntegrationEvent}，既有泄漏点，P3-1a 保留 core 抽象基类不变，当前无可执行排期）。
 */
public class KafkaEventBus implements IntegrationEventBus {

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        // K2 落地：TopicResolver 惰性解析 -> versioned envelope -> EventJsonCodec.encode -> KafkaTemplate.send。
        throw new UnsupportedOperationException("KafkaEventBus.publish not implemented - see 2.1-K2");
    }
}
