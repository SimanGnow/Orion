package com.orion.eventbus.redis;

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
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;

import java.util.concurrent.CompletableFuture;

/**
 * Redis Stream 集成事件发布器。
 * <p>
 * P0-7 P2 修复：注入 {@link RedisStreamProperties}，与消费端共享 stream key 命名规则；
 * 不再硬编码 {@code "event:stream:"} 前缀。业务方自定义 {@code orion.redis.stream.stream-key-prefix}
 * 时，consumer / recovery / publisher 三处一致使用同一 key，不会出现「写入和监听不在同一 stream」的错配。
 * <p>
 * P2-8：序列化改用注入的 {@link EventJsonCodec}（event-bus-redis 自持 Gson），不再依赖 orion-core 的 GsonKit。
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
public class RedisEventBus implements IntegrationEventBus, EventBusImplementation {

    private final RedisStreamService redisStreamService;
    private final RedisStreamProperties properties;
    private final EventJsonCodec codec;
    private final ObjectProvider<TopicResolver> topicResolverProvider;

    /**
     * P3-1b 保留旧 3 参构造器：零破坏 public 签名（§8 #17）。内部持空 provider，publish 时
     * {@code getIfAvailable} 取不到 bean → 惰性 {@code new DefaultTopicResolver()}。
     */
    public RedisEventBus(RedisStreamService redisStreamService,
                         RedisStreamProperties properties,
                         EventJsonCodec codec) {
        this(redisStreamService, properties, codec, null);
    }

    /**
     * P3-1b 新构造器：auto-config 用本签名装配 {@link TopicResolver} provider。
     */
    public RedisEventBus(RedisStreamService redisStreamService,
                         RedisStreamProperties properties,
                         EventJsonCodec codec,
                         ObjectProvider<TopicResolver> topicResolverProvider) {
        this.redisStreamService = redisStreamService;
        this.properties = properties;
        this.codec = codec;
        this.topicResolverProvider = topicResolverProvider;
    }

    @Override
    public String type() {
        return "redis";
    }

    @Override
    public void publish(OutboxDelivery delivery) {
        PublishedEventEnvelope<?> envelope = PublishedEventEnvelope.from(delivery, type());
        String eventStr = codec.encode(envelope);
        String key = properties.buildStreamKey(envelope.topic());
        redisStreamService.sendMessage(key, eventStr);
    }

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        try {
            String eventStr = codec.encode(event);
            // P2-11：注册了 @RegisteredEvent 的事件，在 envelope 根注入 eventType/schemaVersion，
            // 供消费侧 upgrade-on-read（versioned 分支）；未注解事件原样 envelope（legacy，行为不变）。
            RegisteredEvent meta = event.getPayload().getClass().getAnnotation(RegisteredEvent.class);
            if (meta != null) {
                JsonObject root = JsonParser.parseString(eventStr).getAsJsonObject();
                root.addProperty("eventType", meta.type());
                root.addProperty("schemaVersion", meta.version());
                eventStr = root.toString();
            }
            String topic = resolveTopic(event);
            String key = properties.buildStreamKey(topic);
            redisStreamService.sendMessage(key, eventStr);

            return CompletableFuture.completedFuture(event.getEventId());
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /**
     * P3-1b + P3-2a review followup topic 解析：优先 {@link TopicResolver}，未命中回退 {@code payload.getTopic()}
     * （{@code core.IntegrationEvent.getTopic()}，其构造期采用 API {@code @Subscribe} → 类名）。
     *
     * <p>P3-2a 红线（ADR-0003 §2.2 裁决二 + 10 §7.4.2）：{@code @Published} 事件不回退 {@code @Subscribe}/类名。
     * {@link TopicResolver}（{@link DefaultTopicResolver} / {@code TopicRegistry} adapter）对 {@code @Published}
     * 事件只从 {@code @Published.topic} 取值——缺失/空白时返回 {@code null}。本方法在此情况下：
     * <ul>
     *   <li>{@code @Published(delivery≠LOCAL)} + topic 空白 → <b>抛异常</b>（运行期 fail-fast，不 silent fallback
     *       到 {@code getTopic()}；P3-2b 补启动扫描兜底）。</li>
     *   <li>{@code @Published(delivery=LOCAL)} + topic 空白 → 回退 {@code getTopic()}（LOCAL 事件不发 Redis，
     *       但若被发到 Redis bus 则走 legacy topic——silent fallback 无害，因 LOCAL 事件不应跨进程）。</li>
     *   <li>无 {@code @Published} → resolver 未命中时回退 {@code getTopic()}。</li>
     * </ul>
     * 选中的自定义 resolver 返回非 {@code null} 且非空字符串时始终接管 topic；纯空白字符串按既有
     * {@code !isEmpty()} 语义原样保留。
     *
     * <p>类名兜底由 {@code getTopic()} 负责而非 {@link DefaultTopicResolver} —— event-core enforcer
     * 不允许 guava/commons-lang3（{@code CaseFormat} / {@code StringUtils}）依赖。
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

        // P3-2a 红线：@Published 事件不回退 @Subscribe/类名——resolver 对 @Published 事件只返回 @Published.topic 或 null
        com.orion.api.annotation.Published published = payloadClass.getAnnotation(com.orion.api.annotation.Published.class);
        if (published != null) {
            String resolved = null;
            if (IntegrationEvent.class.isAssignableFrom(payloadClass)) {
                resolved = resolver.resolveTopic((Class<? extends IntegrationEvent>) payloadClass);
            }
            if (resolved != null && !resolved.isEmpty()) {
                return resolved;
            }
            // @Published 事件 topic 空白：delivery≠LOCAL → fail-fast；delivery=LOCAL → 回退 getTopic()（LOCAL 不发 Redis）
            if (published.delivery() != com.orion.api.event.Delivery.LOCAL) {
                throw new IllegalStateException(
                        "@Published(delivery=" + published.delivery() + ") 事件 [" + payloadClass.getName()
                                + "] 缺失 topic——跨进程发布必显式 @Published.topic，不回退 @Subscribe/类名"
                                + "（ADR-0003 §2.2 + 10 §7.4.2 红线；P3-2b 补启动扫描兜底）");
            }
            // delivery=LOCAL：LOCAL 事件被发到 Redis bus 是异常用法，回退 getTopic() 不 silent 发到错误 topic
            return event.getPayload().getTopic();
        }

        // 非 @Published 事件：resolver → getTopic() fallback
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
