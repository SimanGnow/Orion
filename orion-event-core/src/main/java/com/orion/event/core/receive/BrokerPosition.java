package com.orion.event.core.receive;

/**
 * Broker position attached by a receive adapter.
 */
public record BrokerPosition(String shard, String position, Kind kind) {

    public static BrokerPosition kafka(String topic, int partition, long offset) {
        return new BrokerPosition(
                "kafka:" + topic + ":" + partition,
                Long.toString(offset),
                Kind.KAFKA_OFFSET);
    }

    public static BrokerPosition redis(String streamKey, String recordId) {
        return new BrokerPosition(
                "redis:" + streamKey,
                recordId,
                Kind.REDIS_RECORD_ID);
    }

    public enum Kind {
        KAFKA_OFFSET,
        REDIS_RECORD_ID
    }
}
