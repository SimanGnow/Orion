package com.orion.api.event;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 事件 routing 元数据载体（P3-2a 最小载体）——纯 JDK POJO，过 orion-api enforcer + ArchUnit 纯度。
 *
 * <p>由 {@code MetadataResolver}（{@code orion-event-core}）从 {@link com.orion.api.annotation.Published}
 * + {@code @RegisteredEvent.version()}（ADR-0003 §2.3 裁决三）+ 事件 payload（{@code arId} / {@code eventId}
 * 派生 {@code partitionKey}）解析生成。本期仅落地承载 routing 元数据的最小子集，<b>不做完整 {@code Message<H,P>}
 * 重构</b>（03 §1 {@code Message<H,P>} 维持草案，避免范围蔓延，ADR-0003 §2.4 范围红线）。
 *
 * <h3>标准键（ADR-0003 §2.1 + 10 §7.4.2 + ADR-0002 §2.3）</h3>
 * <table border="1">
 *   <tr><th>键常量</th><th>值</th><th>来源</th><th>默认值</th></tr>
 *   <tr><td>{@link #KEY_DELIVERY}</td><td>{@code delivery}</td><td>{@link com.orion.api.annotation.Published#delivery()}</td><td>{@link Delivery#LOCAL}</td></tr>
 *   <tr><td>{@link #KEY_TOPIC}</td><td>{@code topic}</td><td>{@link com.orion.api.annotation.Published#topic()}</td><td>{@code delivery≠LOCAL} 必显式 / {@code =LOCAL} 不需要</td></tr>
 *   <tr><td>{@link #KEY_MODE}</td><td>{@code mode}</td><td>{@link com.orion.api.annotation.Published#mode()}</td><td>{@link EventProcessingMode#AUTO}</td></tr>
 *   <tr><td>{@link #KEY_SCHEMA_VERSION}</td><td>{@code schemaVersion}</td><td>{@code @RegisteredEvent.version()}（event-core 解析时填入，api 不依赖）</td><td>无注解则不写入</td></tr>
 *   <tr><td>{@link #KEY_PARTITION_KEY}</td><td>{@code partitionKey}</td><td>{@code MetadataResolver} 按 P2-6 口径派生（{@code arId != null && !blank ? arId : eventId}）</td><td>回退 {@code eventId} 非 null</td></tr>
 * </table>
 *
 * <p>{@code schemaVersion} / {@code partitionKey} 由 event-core 的 {@code MetadataResolver} 在解析时填入，
 * 不在 api 层硬编码——故本类只是 {@code Map<String, String>} 不可变包装 + 类型化 getter，零业务逻辑。
 *
 * <p>线程安全：构造后不可变（{@link #entries()} 返回不可变视图）。
 *
 * @since P3-2a
 */
public final class MessageHeaders {

    /** 标准键：投递通道（{@link Delivery} 名称，如 {@code "LOCAL"} / {@code "DISTRIBUTED"}）。 */
    public static final String KEY_DELIVERY = "delivery";
    /** 标准键：分布式投递主题。 */
    public static final String KEY_TOPIC = "topic";
    /** 标准键：派发模式（{@link EventProcessingMode} 名称）。 */
    public static final String KEY_MODE = "mode";
    /** 标准键：Schema 版本（来自 {@code @RegisteredEvent.version()}，由 event-core 解析填入）。 */
    public static final String KEY_SCHEMA_VERSION = "schemaVersion";
    /** 标准键：分片 / 排序键（P2-6 {@code stream_id} 口径）。 */
    public static final String KEY_PARTITION_KEY = "partitionKey";

    private final Map<String, String> entries;

    private MessageHeaders(Map<String, String> entries) {
        this.entries = Collections.unmodifiableMap(new HashMap<>(Objects.requireNonNull(entries, "entries")));
    }

    /**
     * 构造一个空的 headers 构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 从现有 {@code Map<key, value>} 包装为不可变 headers（拷贝防御）。
     */
    public static MessageHeaders of(Map<String, String> entries) {
        return new MessageHeaders(entries);
    }

    /**
     * 取指定键的值，不存在返回 {@code null}。
     */
    public String get(String key) {
        return entries.get(key);
    }

    /**
     * 取 {@link #KEY_DELIVERY} 对应的 {@link Delivery} 枚举，不存在或值非法返回 {@code null}。
     */
    public Delivery getDelivery() {
        String v = entries.get(KEY_DELIVERY);
        if (v == null || v.isEmpty()) {
            return null;
        }
        try {
            return Delivery.valueOf(v);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 取 {@link #KEY_MODE} 对应的 {@link EventProcessingMode} 枚举，不存在或值非法返回 {@code null}。
     */
    public EventProcessingMode getMode() {
        String v = entries.get(KEY_MODE);
        if (v == null || v.isEmpty()) {
            return null;
        }
        try {
            return EventProcessingMode.valueOf(v);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 取 {@link #KEY_TOPIC} 值，不存在返回 {@code null}。
     */
    public String getTopic() {
        return entries.get(KEY_TOPIC);
    }

    /**
     * 取 {@link #KEY_SCHEMA_VERSION} 值，不存在返回 {@code null}。
     */
    public String getSchemaVersion() {
        return entries.get(KEY_SCHEMA_VERSION);
    }

    /**
     * 取 {@link #KEY_PARTITION_KEY} 值，不存在返回 {@code null}。
     */
    public String getPartitionKey() {
        return entries.get(KEY_PARTITION_KEY);
    }

    /**
     * 返回不可变 entries 视图。
     */
    public Map<String, String> entries() {
        return entries;
    }

    /**
     * Builder——供 {@code MetadataResolver}（event-core）链式填入标准键 + 自定义键。
     */
    public static final class Builder {
        private final Map<String, String> backing = new HashMap<>();

        public Builder delivery(Delivery delivery) {
            if (delivery != null) {
                backing.put(KEY_DELIVERY, delivery.name());
            }
            return this;
        }

        public Builder topic(String topic) {
            if (topic != null && !topic.isEmpty()) {
                backing.put(KEY_TOPIC, topic);
            }
            return this;
        }

        public Builder mode(EventProcessingMode mode) {
            if (mode != null) {
                backing.put(KEY_MODE, mode.name());
            }
            return this;
        }

        public Builder schemaVersion(int version) {
            backing.put(KEY_SCHEMA_VERSION, Integer.toString(version));
            return this;
        }

        public Builder partitionKey(String partitionKey) {
            if (partitionKey != null && !partitionKey.isEmpty()) {
                backing.put(KEY_PARTITION_KEY, partitionKey);
            }
            return this;
        }

        public Builder put(String key, String value) {
            if (key != null && !key.isEmpty() && value != null) {
                backing.put(key, value);
            }
            return this;
        }

        public MessageHeaders build() {
            return new MessageHeaders(backing);
        }
    }
}