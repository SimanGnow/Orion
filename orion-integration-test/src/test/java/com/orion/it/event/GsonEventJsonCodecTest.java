package com.orion.it.event;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.test.event.FakeEventJsonCodec;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P2-8：生产事件 JSON codec（{@code GsonEventJsonCodec}，event-bus-redis 自持 Gson）端到端。
 *
 * <p>消化 P1-9 carve-out #7：orion-core 移除 Gson 后，总线侧编解码经 {@link EventJsonCodec} 抽象。本测试同时
 * 跨 event-bus-redis（新 codec）与 orion-outbox-jpa（迁入的 {@code GsonKit}）验证<b>字节格式不变</b>（验收 ④），
 * 并接入 P2-5 升级链 + P2-4 类型注册表跑通 {@link EventJsonCodec#decodeWithUpgrade}（{@code EventUpgrader} 契约
 * 所述「真实 codec 接入由 P2-8 完成」）。</p>
 */
class GsonEventJsonCodecTest {

    private static final String TYPE = "order.created";

    /** 含 HTML 敏感字符 + Instant 字段的样本，覆盖 disableHtmlEscaping 与 Instant 适配两处格式要点。 */
    static class SampleEvent {
        String name;
        int amount;
        Instant occurredAt;
        String currency;

        SampleEvent() {
        }

        SampleEvent(String name, int amount, Instant occurredAt) {
            this.name = name;
            this.amount = amount;
            this.occurredAt = occurredAt;
        }
    }

    @Test
    void encodeBytesIdenticalToRelocatedGsonKit() {
        // 验收 ④：总线侧 GsonEventJsonCodec 与持久化侧（迁入 outbox-jpa 的）GsonKit 同配置，编码字节必须逐字一致
        SampleEvent sample = new SampleEvent("a&b=c", 100, Instant.parse("2026-01-02T03:04:05Z"));
        EventJsonCodec codec = new GsonEventJsonCodec();

        assertThat(codec.encode(sample)).isEqualTo(GsonKit.toJson(sample));
    }

    @Test
    void encodeProducesStableWireFormat() {
        // 固定线上字节：disableHtmlEscaping 让 & = 原样保留（默认 Gson 会转义为 & =）；
        // Instant 经适配器序列化为 ISO-8601 字符串；null 字段省略
        SampleEvent sample = new SampleEvent("a&b=c", 100, Instant.parse("2026-01-02T03:04:05Z"));
        EventJsonCodec codec = new GsonEventJsonCodec();

        assertThat(codec.encode(sample))
                .isEqualTo("{\"name\":\"a&b=c\",\"amount\":100,\"occurredAt\":\"2026-01-02T03:04:05Z\"}");
    }

    @Test
    void decodeRoundTrips() {
        EventJsonCodec codec = new GsonEventJsonCodec();
        SampleEvent sample = new SampleEvent("hello", 42, Instant.parse("2026-01-02T03:04:05Z"));

        SampleEvent back = codec.decode(codec.encode(sample), SampleEvent.class);

        assertThat(back.name).isEqualTo("hello");
        assertThat(back.amount).isEqualTo(42);
        assertThat(back.occurredAt).isEqualTo(Instant.parse("2026-01-02T03:04:05Z"));
    }

    @Test
    void decodeWithUpgradeAppliesChainThenResolvesType() {
        // P2-5 升级器：v1 JSON 补 currency；P2-4 注册表：(TYPE,2) -> SampleEvent。decodeWithUpgrade 先升级再解析
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrencyUpgrader()));
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of());
        registry.register(TYPE, 2, SampleEvent.class);
        EventJsonCodec codec = new GsonEventJsonCodec(upgraders, registry);

        Object decoded = codec.decodeWithUpgrade("{\"name\":\"x\"}", TYPE, 1, 2);

        assertThat(decoded).isInstanceOf(SampleEvent.class);
        assertThat(((SampleEvent) decoded).name).isEqualTo("x");
        assertThat(((SampleEvent) decoded).currency).isEqualTo("CNY");
    }

    @Test
    void decodeWithUpgradeWithoutApplicableUpgraderDecodesOriginalAtTargetType() {
        // 无适用升级器：原 JSON 不变，仍按 (TYPE, toVersion) 解析（acceptance ②「无升级器原样反序列化」）
        EventUpgraderFactory empty = new EventUpgraderFactory(List.of());
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of());
        registry.register(TYPE, 1, SampleEvent.class);
        EventJsonCodec codec = new GsonEventJsonCodec(empty, registry);

        Object decoded = codec.decodeWithUpgrade("{\"name\":\"x\",\"amount\":7}", TYPE, 1, 1);

        assertThat(((SampleEvent) decoded).name).isEqualTo("x");
        assertThat(((SampleEvent) decoded).amount).isEqualTo(7);
        assertThat(((SampleEvent) decoded).currency).isNull();
    }

    @Test
    void decodeWithUpgradeWithoutRegistryFailsFast() {
        // 纯 redis 上下文无 starter-core 装配时 registry 缺失：decodeWithUpgrade 显式抛错而非静默错解
        EventJsonCodec codec = new GsonEventJsonCodec();

        assertThatThrownBy(() -> codec.decodeWithUpgrade("{\"name\":\"x\"}", TYPE, 1, 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EventTypeRegistry");
    }

    @Test
    void decodeToLatestUpgradesToLatestRegisteredVersion() {
        // P2-11：decodeToLatest 自动以 latestVersion 为目标——v1 JSON 升级到 v2（补 currency）再解析。
        // 注意 decodeToLatest 走 registry.resolveForRead → registry 自身的 upgraderFactory，故工厂须给 registry。
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrencyUpgrader()));
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(TYPE, 1, SampleEvent.class);
        registry.register(TYPE, 2, SampleEvent.class);
        EventJsonCodec codec = new GsonEventJsonCodec(null, registry);

        Object decoded = codec.decodeToLatest("{\"name\":\"x\"}", TYPE, 1);

        assertThat(decoded).isInstanceOf(SampleEvent.class);
        assertThat(((SampleEvent) decoded).name).isEqualTo("x");
        assertThat(((SampleEvent) decoded).currency).isEqualTo("CNY"); // 升到 latest=2
    }

    @Test
    void decodeToLatestNoUpgradeWhenStoredIsLatest() {
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), new EventUpgraderFactory(List.of()));
        registry.register(TYPE, 1, SampleEvent.class); // 仅 v1，latest=1
        EventJsonCodec codec = new GsonEventJsonCodec(null, registry);

        Object decoded = codec.decodeToLatest("{\"name\":\"x\",\"amount\":7}", TYPE, 1);

        assertThat(((SampleEvent) decoded).amount).isEqualTo(7);
        assertThat(((SampleEvent) decoded).currency).isNull(); // 已是 latest，不升级
    }

    @Test
    void decodeToLatestWithoutRegistryFailsFast() {
        // registry 缺失 → 抛错（消费侧 IntegrationEventDeserializer 捕获后退化 legacy 分支）
        EventJsonCodec codec = new GsonEventJsonCodec();

        assertThatThrownBy(() -> codec.decodeToLatest("{\"name\":\"x\"}", TYPE, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EventTypeRegistry");
    }

    /** 单步升级器：JSON 中间态补 currency（沿用 P2-5 测试的 Map 变换风格，用 FakeEventJsonCodec 编解码）。 */
    private static EventUpgrader addCurrencyUpgrader() {
        FakeEventJsonCodec fake = new FakeEventJsonCodec();
        return new EventUpgrader() {
            @Override
            public String eventType() {
                return TYPE;
            }

            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public String upgrade(String json) {
                Map<String, Object> m = fake.decode(json);
                m.put("currency", "CNY");
                return fake.encode(m);
            }
        };
    }
}
