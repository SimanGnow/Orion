package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.starter.autoconfigure.EventTypeRegistryConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P2-9 ①：事件 Schema 升级<b>装配链</b>端到端（真实 Spring registry / factory / codec / upgrader；<b>非</b>消息流读写链路）。
 *
 * <p>验证 P2-8 生产 codec（{@link GsonEventJsonCodec#decodeWithUpgrade}）经 starter-core 真实装配的
 * {@link EventTypeRegistry}（{@code @RegisteredEvent} 扫描注册）+ {@link EventUpgraderFactory}（从真实
 * {@link EventUpgrader} bean 构造）跑通「v1 JSON → 升级链 → 目标版本 typed 对象」。这替换 P2-5 用
 * {@code FakeEventJsonCodec} + 手搭 registry 的验证（收口 P2-5 已知遗留 #2：真实 codec；#3：经真实装配校验单步语义）。</p>
 *
 * <p><b>边界（用户裁决）</b>：本 IT 只验证<b>装配链</b>——真实 bean 装配 + 生产 codec。<b>不</b>覆盖真实消息流
 * upgrade-on-read（Redis 版本化 envelope、outbox read-path upgrade、{@code EventTypeRegistry.latestVersion()}），
 * 那是独立的生产链路改造，另列 P2-10/2.1。升级链是纯逻辑，故本 IT 不需 Testcontainers。</p>
 */
@SpringBootTest(classes = EventUpgradeIT.TestApp.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = "orion.event.scan-packages=com.orion.it.event")
class EventUpgradeIT {

    /** 测试事件类型；用唯一前缀避免与同包其它 @RegisteredEvent（当前无）冲突。 */
    static final String TYPE = "p2-9.order.created";

    /** 无任何 upgrader 注册的事件类型——验证「版本前进但无升级器」路径。 */
    static final String PAYMENT_TYPE = "p2-9.payment.created";

    @SpringBootConfiguration
    @Import(EventTypeRegistryConfig.class)
    static class TestApp {
        /** The scan package contains a valid DISTRIBUTED fixture; satisfy the U2 startup capability contract. */
        @Bean
        EventBusImplementation eventUpgradeNeutralBroker() {
            return new EventBusImplementation() {
                @Override
                public String type() {
                    return "event-upgrade-test";
                }

                @Override
                public void publish(OutboxDelivery delivery) {
                    throw new AssertionError("schema-upgrade test must not publish");
                }
            };
        }

        /** 真实 EventUpgrader bean：v1 JSON 补 currency（升 1→2）。 */
        @Bean
        EventUpgrader orderCreatedV1ToV2() {
            return upgrader(1, json -> json.addProperty("currency", "CNY"));
        }

        /** 真实 EventUpgrader bean：v2 JSON 补 region（升 2→3），证明多级链按版本顺序串联。 */
        @Bean
        EventUpgrader orderCreatedV2ToV3() {
            return upgrader(2, json -> json.addProperty("region", "CN"));
        }
    }

    @Autowired
    private EventTypeRegistry registry;
    @Autowired
    private EventUpgraderFactory upgraderFactory;

    /** 真实生产 codec，注入真实装配的升级器工厂 + 类型注册表（与 OrionEventBusRedisAutoConfig 同构）。 */
    private EventJsonCodec codec() {
        return new GsonEventJsonCodec(upgraderFactory, registry);
    }

    @Test
    void v1JsonUpgradedToV2TypedObject() {
        Object decoded = codec().decodeWithUpgrade("{\"orderId\":\"o1\",\"amount\":100}", TYPE, 1, 2);

        assertThat(decoded).isInstanceOf(OrderCreatedV2.class);
        OrderCreatedV2 v2 = (OrderCreatedV2) decoded;
        assertThat(v2.orderId).isEqualTo("o1");
        assertThat(v2.amount).isEqualTo(100);      // int 字段经升级链（JsonObject 保型）未被破坏
        assertThat(v2.currency).isEqualTo("CNY");  // v1→v2 升级器补入
    }

    @Test
    void multiLevelV1ToV3AppliesUpgradersInVersionOrder() {
        Object decoded = codec().decodeWithUpgrade("{\"orderId\":\"o2\",\"amount\":50}", TYPE, 1, 3);

        assertThat(decoded).isInstanceOf(OrderCreatedV3.class);
        OrderCreatedV3 v3 = (OrderCreatedV3) decoded;
        assertThat(v3.currency).isEqualTo("CNY"); // 经 v1→v2
        assertThat(v3.region).isEqualTo("CN");    // 经 v2→v3
    }

    @Test
    void sameFromToVersionShortCircuitsToOriginalType() {
        // from==to → EventUpgraderFactory 直接短路（from>=to），按已注册 v1 类原样反序列化
        Object decoded = codec().decodeWithUpgrade("{\"orderId\":\"o3\",\"amount\":7}", TYPE, 1, 1);

        assertThat(decoded).isInstanceOf(OrderCreatedV1.class);
        assertThat(((OrderCreatedV1) decoded).amount).isEqualTo(7);
    }

    @Test
    void versionAdvancesButNoApplicableUpgraderDecodesOriginalAtTargetType() {
        // 真正的「无适用升级器」路径：toVersion 前进（1→2）但该 eventType 未注册任何 upgrader
        // → findUpgrader 返回空（非 from>=to 短路）→ 原 JSON 不变 → resolve 到 v2 类反序列化（新字段留空）
        Object decoded = codec().decodeWithUpgrade(
                "{\"paymentId\":\"pay-1\",\"amount\":500}", PAYMENT_TYPE, 1, 2);

        assertThat(decoded).isInstanceOf(PaymentCreatedV2.class);
        PaymentCreatedV2 v2 = (PaymentCreatedV2) decoded;
        assertThat(v2.paymentId).isEqualTo("pay-1");
        assertThat(v2.amount).isEqualTo(500L);
        assertThat(v2.method).as("无升级器：原 JSON 不含 method，解到 v2 类后留 null").isNull();
    }

    @Test
    void missingUpgraderStepFailsFast() {
        // 请求 1→4，仅注册 v1→v2 / v2→v3（缺 v3→v4）→ 升级链缺环 fail-fast，不静默错解
        assertThatThrownBy(() -> codec().decodeWithUpgrade("{\"orderId\":\"o4\"}", TYPE, 1, 4))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺环");
    }

    /** 单步升级器：解析 JSON → 变换 {@link JsonObject}（保型，int 不被转 double）→ 重新序列化。 */
    private static EventUpgrader upgrader(int fromVersion, Consumer<JsonObject> mutate) {
        return new EventUpgrader() {
            @Override
            public String eventType() {
                return TYPE;
            }

            @Override
            public int fromVersion() {
                return fromVersion;
            }

            @Override
            public String upgrade(String json) {
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                mutate.accept(obj);
                return obj.toString();
            }
        };
    }

    // ---------- @RegisteredEvent 测试事件（由 RegisteredEventRegistrar 扫描进 registry）----------

    @RegisteredEvent(type = TYPE, version = 1)
    public static class OrderCreatedV1 {
        public String orderId;
        public int amount;
    }

    @RegisteredEvent(type = TYPE, version = 2)
    public static class OrderCreatedV2 {
        public String orderId;
        public int amount;
        public String currency;
    }

    @RegisteredEvent(type = TYPE, version = 3)
    public static class OrderCreatedV3 {
        public String orderId;
        public int amount;
        public String currency;
        public String region;
    }

    // ---------- 无 upgrader 的事件类型（验证版本前进但无升级器）----------

    @RegisteredEvent(type = PAYMENT_TYPE, version = 1)
    public static class PaymentCreatedV1 {
        public String paymentId;
        public long amount;
    }

    @RegisteredEvent(type = PAYMENT_TYPE, version = 2)
    public static class PaymentCreatedV2 {
        public String paymentId;
        public long amount;
        public String method;
    }
}
