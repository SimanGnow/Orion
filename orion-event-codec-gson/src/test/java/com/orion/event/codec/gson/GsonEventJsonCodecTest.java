package com.orion.event.codec.gson;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GsonEventJsonCodecTest {

    private static final String TYPE = "orders.created";

    @Test
    void encodeAndDecodePreserveStableWireFormat() {
        EventJsonCodec codec = new GsonEventJsonCodec();
        SampleEvent event = new SampleEvent("e1", Instant.parse("2026-01-02T03:04:05Z"), "a&b=c", "CNY");

        assertThat(codec.encode(event))
                .isEqualTo("{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\","
                        + "\"name\":\"a&b=c\",\"currency\":\"CNY\"}");
        SampleEvent decoded = codec.decode(codec.encode(event), SampleEvent.class);
        assertThat(decoded.getId()).isEqualTo("e1");
        assertThat(decoded.getRaisedAt()).isEqualTo(event.getRaisedAt());
    }

    @Test
    void decodeWithUpgradeAppliesChainThenResolvesType() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrency()));
        EventTypeRegistry registry = registry(upgraders);
        EventJsonCodec codec = new GsonEventJsonCodec(upgraders, registry);

        SampleEvent decoded = (SampleEvent) codec.decodeWithUpgrade(
                "{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\",\"name\":\"x\"}",
                TYPE, 1, 2);

        assertThat(decoded.getCurrency()).isEqualTo("CNY");
    }

    @Test
    void decodeToLatestUsesTreePathWhenAlreadyLatest() {
        EventTypeRegistry registry = registry(new EventUpgraderFactory());
        GsonEventJsonCodec codec = new GsonEventJsonCodec(null, registry);
        JsonObject payload = JsonParser.parseString(
                "{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\",\"name\":\"x\"}")
                .getAsJsonObject();

        SampleEvent decoded = (SampleEvent) ((TreeEventJsonCodec) codec)
                .decodeToLatest(payload, TYPE, 2);

        assertThat(decoded.getName()).isEqualTo("x");
    }

    @Test
    void decodeToLatestTreePathAppliesUpgrade() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrency()));
        EventTypeRegistry registry = registry(upgraders);
        GsonEventJsonCodec codec = new GsonEventJsonCodec(null, registry);
        JsonObject payload = JsonParser.parseString(
                "{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\",\"name\":\"x\"}")
                .getAsJsonObject();

        SampleEvent decoded = (SampleEvent) ((TreeEventJsonCodec) codec)
                .decodeToLatest(payload, TYPE, 1);

        assertThat(decoded.getCurrency()).isEqualTo("CNY");
    }

    @Test
    void decodeToLatestTreePathFailsWhenRegistryMissing() {
        GsonEventJsonCodec codec = new GsonEventJsonCodec();

        assertThatThrownBy(() -> ((TreeEventJsonCodec) codec).decodeToLatest(
                new JsonObject(), TYPE, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TYPE);
    }

    @Test
    void decodeToLatestTreePathFailsOnMissingUpgradeLink() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(),
                new EventUpgraderFactory(List.of(step(1))));
        registry.register(TYPE, 1, SampleEvent.class);
        registry.register(TYPE, 3, SampleEvent.class);
        GsonEventJsonCodec codec = new GsonEventJsonCodec(null, registry);

        assertThatThrownBy(() -> ((TreeEventJsonCodec) codec).decodeToLatest(
                new JsonObject(), TYPE, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺环");
    }

    private static EventTypeRegistry registry(EventUpgraderFactory upgraders) {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(TYPE, 1, SampleEvent.class);
        registry.register(TYPE, 2, SampleEvent.class);
        return registry;
    }

    private static EventUpgrader addCurrency() {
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
                JsonObject payload = JsonParser.parseString(json).getAsJsonObject();
                payload.addProperty("currency", "CNY");
                return payload.toString();
            }
        };
    }

    private static EventUpgrader step(int fromVersion) {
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
                return json;
            }
        };
    }

    static final class SampleEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;
        private String name;
        private String currency;

        SampleEvent() {
        }

        SampleEvent(String id, Instant raisedAt, String name, String currency) {
            this.id = id;
            this.raisedAt = raisedAt;
            this.name = name;
            this.currency = currency;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        String getName() {
            return name;
        }

        String getCurrency() {
            return currency;
        }
    }
}
