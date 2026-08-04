package com.orion.eventbus.redis;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import com.orion.event.transport.EventTransport;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.extern.slf4j.Slf4j;

/**
 * Redis Stream 集成事件发布器。
 * <p>
 * P0-7 P2 修复：注入 {@link RedisStreamProperties}，与消费端共享 stream key 命名规则；
 * 不再硬编码 {@code "event:stream:"} 前缀。业务方自定义 {@code orion.redis.stream.stream-key-prefix}
 * 时，consumer / recovery / publisher 三处一致使用同一 key，不会出现「写入和监听不在同一 stream」的错配。
 * <p>
 * P2-8：序列化改用注入的 {@link EventJsonCodec}（event-bus-redis 自持 Gson）。
 * <p>
 * P3-1b：发布路径 topic 消费点从 {@code event.getPayload().getTopic()} 切到 {@link TopicResolver} 优先解析，
 * {@code getTopic()} 降级为 legacy fallback（[ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md)
 * §2.2 裁决二）。装配策略：redis auto-config 不注册 fallback resolver bean（其 {@code @AutoConfigureBefore}
 * 会抢先 starter-core 装饰 resolver，验收⑦⑧），改为持 {@code ObjectProvider<TopicResolver>} 在 publish 时
 * 惰性 {@code getIfAvailable(DefaultTopicResolver::new)}（对象级兜底，非构造期解析）。standalone redis
 * （无 starter-core）下取不到 bean → 用 {@link DefaultTopicResolver}（仅 api `@Subscribe`）→ 未命中再回退
 * {@code payload.getTopic()}（API {@code @Subscribe} 或核心事件基类的类名 fallback）。
 */
@Slf4j
public class RedisEventBus implements EventTransport {

    private final RedisStreamService redisStreamService;
    private final RedisStreamProperties properties;
    private final EventJsonCodec codec;
    public RedisEventBus(RedisStreamService redisStreamService,
                         RedisStreamProperties properties,
                         EventJsonCodec codec) {
        this.redisStreamService = redisStreamService;
        this.properties = properties;
        this.codec = codec;
    }

    @Override
    public String transportTarget() {
        return "redis";
    }

    @Override
    public void send(OutboxDelivery delivery) {
        PublishedEventEnvelope<?> envelope = PublishedEventEnvelope.from(delivery, transportTarget());
        String eventStr = codec.encode(envelope);
        String key = properties.buildStreamKey(envelope.topic());
        redisStreamService.sendMessage(key, eventStr);
    }

}
