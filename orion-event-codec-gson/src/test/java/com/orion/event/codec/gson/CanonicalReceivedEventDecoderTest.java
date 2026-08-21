package com.orion.event.codec.gson;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CanonicalReceivedEventDecoderTest {

    private static final String VALID = "{\"eventId\":\"e1\",\"timestamp\":\"2026-01-02T03:04:05Z\","
            + "\"eventType\":\"orders.created\",\"schemaVersion\":2,\"topic\":\"orders\","
            + "\"partitionKey\":\"ar-1\",\"originConsumerId\":\"consumer-a\","
            + "\"payload\":{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\"},"
            + "\"future\":true}";

    @Test
    void parsesCanonicalMetadataWithoutCallingCodec() {
        AtomicInteger calls = new AtomicInteger();
        CanonicalReceivedEventDecoder decoder = new CanonicalReceivedEventDecoder(new StubCodec((json, type, version) -> {
            calls.incrementAndGet();
            return null;
        }));

        ParsedCanonicalEvent parsed = decoder.parse(VALID);

        assertThat(parsed.eventId()).isEqualTo("e1");
        assertThat(parsed.timestamp()).isEqualTo(Instant.parse("2026-01-02T03:04:05Z"));
        assertThat(parsed.eventType()).isEqualTo("orders.created");
        assertThat(parsed.schemaVersion()).isEqualTo(2);
        assertThat(parsed.topic()).isEqualTo("orders");
        assertThat(parsed.partitionKey()).isEqualTo("ar-1");
        assertThat(calls).hasValue(0);
    }

    @Test
    void acceptsEquivalentIntegerJsonNumberSpellings() {
        for (String version : new String[]{"1", "1.0", "1e0"}) {
            assertThat(new CanonicalReceivedEventDecoder(new StubCodec((json, type, v) -> null))
                    .parse(bodyWith("schemaVersion", version)).schemaVersion()).isEqualTo(1);
        }
    }

    @Test
    void rejectsBlankBodyAndInvalidRoot() {
        assertParseError(null, "canonical envelope must not be blank");
        assertParseError("  ", "canonical envelope must not be blank");
        assertParseError("[]", "canonical envelope must be a JSON object");
        assertThatThrownBy(() -> decoder().parse("{"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("canonical envelope must be valid JSON")
                .hasCauseInstanceOf(JsonParseException.class);
    }

    @Test
    void rejectsInvalidRequiredTextAndTimestamp() {
        for (String field : new String[]{"eventId", "eventType", "topic", "partitionKey"}) {
            assertParseError(bodyWith(field, "null"), field + " must be a non-blank JSON string");
            assertParseError(bodyWith(field, "1"), field + " must be a non-blank JSON string");
            assertParseError(bodyWith(field, "\" \""), field + " must be a non-blank JSON string");
        }
        assertParseError(bodyWith("timestamp", "null"), "timestamp must be a non-blank JSON string");
        assertParseError(bodyWith("timestamp", "1"), "timestamp must be a non-blank JSON string");
        assertParseError(bodyWith("timestamp", "\"not-an-instant\""),
                "timestamp must be an ISO-8601 instant");
    }

    @Test
    void rejectsInvalidSchemaVersionAndPayload() {
        for (String value : new String[]{"null", "\"1\"", "true", "1.5", "0", "-1", "2147483648"}) {
            assertParseError(bodyWith("schemaVersion", value),
                    "schemaVersion must be a positive 32-bit integer");
        }
        assertParseError(bodyWith("payload", "null"), "payload must be a JSON object");
        assertParseError(bodyWith("payload", "[]"), "payload must be a JSON object");
    }

    @Test
    void decodeWrapsOriginalCauseAndValidatesDomainEvent() {
        IllegalStateException original = new IllegalStateException("registry failed");
        CanonicalReceivedEventDecoder failing = new CanonicalReceivedEventDecoder(
                new StubCodec((json, type, version) -> {
                    throw original;
                }));
        ParsedCanonicalEvent parsed = failing.parse(VALID);

        assertThatThrownBy(() -> failing.decode(parsed))
                .isInstanceOf(CanonicalPayloadDecodingException.class)
                .hasMessage("canonical payload decode failed: eventType=orders.created, schemaVersion=2")
                .hasCause(original);

        CanonicalReceivedEventDecoder nonEvent = new CanonicalReceivedEventDecoder(
                new StubCodec((json, type, version) -> "not an event"));
        assertThatThrownBy(() -> nonEvent.decode(nonEvent.parse(VALID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("canonical payload must decode to DomainEvent: eventType=orders.created, schemaVersion=2");
    }

    @Test
    void validatesOriginOnlyAfterTypedDecode() {
        CanonicalReceivedEventDecoder decoder = new CanonicalReceivedEventDecoder(
                new StubCodec((json, type, version) -> new TestEvent("e1")));
        String invalidOrigin = VALID.replace("\"consumer-a\"", "1");

        assertThatThrownBy(() -> decoder.decode(decoder.parse(invalidOrigin)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("originConsumerId must be a non-blank JSON string when present");
        assertThat(decoder.decode(decoder.parse(VALID)).originConsumerId()).isEqualTo("consumer-a");
    }

    private CanonicalReceivedEventDecoder decoder() {
        return new CanonicalReceivedEventDecoder(new StubCodec((json, type, version) -> null));
    }

    private void assertParseError(String body, String message) {
        assertThatThrownBy(() -> decoder().parse(body))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    private static String bodyWith(String field, String value) {
        var root = JsonParser.parseString(VALID).getAsJsonObject();
        root.add(field, JsonParser.parseString(value));
        return root.toString();
    }

    private static final class StubCodec implements EventJsonCodec {
        private final Decoder decoder;

        private StubCodec(Decoder decoder) {
            this.decoder = decoder;
        }

        @Override
        public String encode(Object event) {
            return "";
        }

        @Override
        public <T> T decode(String json, Class<T> type) {
            return null;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            return null;
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            return decoder.decode(json, eventType, fromVersion);
        }
    }

    @FunctionalInterface
    private interface Decoder {
        Object decode(String json, String eventType, int fromVersion);
    }

    private static final class TestEvent implements DomainEvent {
        private final String id;

        private TestEvent(String id) {
            this.id = id;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-01-02T03:04:05Z");
        }
    }
}
