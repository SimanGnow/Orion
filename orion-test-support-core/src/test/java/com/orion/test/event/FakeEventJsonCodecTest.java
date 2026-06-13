package com.orion.test.event;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FakeEventJsonCodecTest {

    private final FakeEventJsonCodec codec = new FakeEventJsonCodec();

    @Test
    void decodeParsesJsonToMap() {
        Map<String, Object> decoded = codec.decode("{\"name\":\"order-1\",\"amount\":100}");

        assertThat(decoded).containsEntry("name", "order-1");
        assertThat(((Number) decoded.get("amount")).intValue()).isEqualTo(100);
    }

    @Test
    void encodeThenDecodeRoundTrips() {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("type", "order.created");
        attributes.put("version", 2);

        Map<String, Object> roundTripped = codec.decode(codec.encode(attributes));

        assertThat(roundTripped).containsEntry("type", "order.created");
        assertThat(((Number) roundTripped.get("version")).intValue()).isEqualTo(2);
    }
}
