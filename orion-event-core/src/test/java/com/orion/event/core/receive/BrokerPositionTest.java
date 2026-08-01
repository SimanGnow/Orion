package com.orion.event.core.receive;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BrokerPositionTest {

    @Test
    void createsKafkaPositionFromRecordCoordinates() {
        BrokerPosition position = BrokerPosition.kafka("orders", 2, 41L);

        assertThat(position.shard()).isEqualTo("kafka:orders:2");
        assertThat(position.position()).isEqualTo("41");
        assertThat(position.kind()).isEqualTo(BrokerPosition.Kind.KAFKA_OFFSET);
    }

    @Test
    void createsRedisPositionFromStreamCoordinates() {
        BrokerPosition position = BrokerPosition.redis("event:orders", "171-3");

        assertThat(position.shard()).isEqualTo("redis:event:orders");
        assertThat(position.position()).isEqualTo("171-3");
        assertThat(position.kind()).isEqualTo(BrokerPosition.Kind.REDIS_RECORD_ID);
    }
}
