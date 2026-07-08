package com.orion.eventbus.kafka.codec;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;

import java.time.Instant;
import java.util.Optional;

/**
 * {@link EventJsonCodec} 的 Gson 实现（2.1-K2）--`orion-event-bus-kafka` <b>自持 Gson</b>（ADR-0005 §2.3），
 * 与 Redis 的 {@code GsonEventJsonCodec} 共享 {@link EventJsonCodec} 接口但<b>独立装配</b>，避免跨 adapter
 * 耦合序列化库版本 / 依赖 starter-redis 引入无关 lettuce/Redisson。
 *
 * <p>Gson 配置与 Redis 版（及原 {@code com.orion.core.kit.GsonKit}）<b>完全一致</b>（{@code disableHtmlEscaping}
 * + Instant 适配 + {@code yyyy-MM-dd HH:mm:ss}），保证 codec.encode 输出字节等价（验收⑤）。{@link #decodeWithUpgrade}
 * / {@link #decodeToLatest} 接入 P2-5 升级链 + P2-4 类型注册表（K3 消费路径复用）。upgraderFactory / registry 可为空
 * （纯 kafka 上下文无 starter-core 装配时按无升级 + 显式异常处理）。</p>
 */
public class GsonEventJsonCodec implements EventJsonCodec {

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .registerTypeAdapter(Instant.class, (JsonSerializer<Instant>) (src, type, ctx) -> new JsonPrimitive(src.toString()))
            .registerTypeAdapter(Instant.class, (JsonDeserializer<Instant>) (json, type, ctx) -> Instant.parse(json.getAsString()))
            .setDateFormat("yyyy-MM-dd HH:mm:ss")
            .create();

    private final EventUpgraderFactory upgraderFactory;
    private final EventTypeRegistry registry;

    public GsonEventJsonCodec() {
        this(null, null);
    }

    public GsonEventJsonCodec(EventUpgraderFactory upgraderFactory, EventTypeRegistry registry) {
        this.upgraderFactory = upgraderFactory;
        this.registry = registry;
    }

    @Override
    public String encode(Object event) {
        return GSON.toJson(event);
    }

    @Override
    public <T> T decode(String json, Class<T> type) {
        return GSON.fromJson(json, type);
    }

    @Override
    public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
        // 1) 先升级 JSON 中间态（P2-5）：无升级器/无工厂则原样
        String upgraded = json;
        if (upgraderFactory != null) {
            Optional<EventUpgrader> upgrader = upgraderFactory.findUpgrader(eventType, fromVersion, toVersion);
            if (upgrader.isPresent()) {
                upgraded = upgrader.get().upgrade(json);
            }
        }
        // 2) 再按 (eventType, toVersion) 解析目标类（P2-4）并反序列化
        if (registry == null) {
            throw new IllegalStateException("EventTypeRegistry 缺失，无法 decodeWithUpgrade eventType=" + eventType);
        }
        Class<?> type = registry.resolve(eventType, toVersion);
        return GSON.fromJson(upgraded, type);
    }

    @Override
    public Object decodeToLatest(String json, String eventType, int fromVersion) {
        // P2-11：升到最新注册版本--复用 P2-10 resolveForRead（latestVersion + 升级链 + 类型路由），再反序列化
        if (registry == null) {
            throw new IllegalStateException("EventTypeRegistry 缺失，无法 decodeToLatest eventType=" + eventType);
        }
        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead(eventType, fromVersion, json);
        return GSON.fromJson(resolved.json(), resolved.type());
    }
}
