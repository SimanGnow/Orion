package com.orion.event.core.integration;

/**
 * 简单 {@link BrokerPosition} 值对象（由 broker adapter 构造）。
 *
 * @since 2.1-C3a
 */
public record SimpleBrokerPosition(String shard, String position, Kind kind) implements BrokerPosition {

    /**
     * Kafka broker 位点。
     *
     * @param topic     Kafka topic
     * @param partition Kafka partition
     * @param offset    Kafka offset
     */
    public static SimpleBrokerPosition kafka(String topic, int partition, long offset) {
        return new SimpleBrokerPosition(
                "kafka:" + topic + ":" + partition,
                Long.toString(offset),
                Kind.KAFKA_OFFSET
        );
    }

    /**
     * Redis Stream broker 位点。
     *
     * @param streamKey Redis stream key
     * @param recordId  Redis Stream RecordId（{@code <毫秒>-<序号>}）
     */
    public static SimpleBrokerPosition redis(String streamKey, String recordId) {
        return new SimpleBrokerPosition(
                "redis:" + streamKey,
                recordId,
                Kind.REDIS_RECORD_ID
        );
    }

    @Override
    public String getShard() { return shard; }

    @Override
    public String getPosition() { return position; }

    @Override
    public Kind getKind() { return kind; }
}
