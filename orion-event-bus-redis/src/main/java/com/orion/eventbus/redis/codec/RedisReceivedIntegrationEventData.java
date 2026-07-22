package com.orion.eventbus.redis.codec;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.integration.SimpleBrokerPosition;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Redis 接收侧 positioned 集成事件数据（C3a）。
 *
 * <p>实现 {@link PositionedIntegrationEventData}，携带 {@link BrokerPosition}
 *（shard = {@code redis:<streamKey>}，position = RecordId {@code <毫秒>-<序号>}，kind = REDIS_RECORD_ID）。
 * 由 {@link com.orion.eventbus.redis.RedisStreamListener}（首投）和
 * {@link com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler}（PEL 重投）构造。</p>
 */
@Getter
@Setter
@NoArgsConstructor
public class RedisReceivedIntegrationEventData
        implements PositionedIntegrationEventData<IntegrationEvent> {

    private String eventId;
    private Instant timestamp;
    private String topic;
    private IntegrationEvent payload;
    /** C3a: broker 位点（由 listener/recovery 从 Stream entry 填充）。 */
    private BrokerPosition brokerPosition;

    @Override
    public Class<IntegrationEvent> getType() {
        return IntegrationEvent.class;
    }

    /**
     * 从既有 {@link IntegrationEventData} + Redis stream 元数据构造 positioned data。
     */
    public static RedisReceivedIntegrationEventData from(
            IntegrationEventData<?> source, String streamKey, String recordId) {
        RedisReceivedIntegrationEventData result = new RedisReceivedIntegrationEventData();
        result.setEventId(source.getEventId());
        result.setTimestamp(source.getTimestamp());
        result.setTopic(source.getTopic());
        @SuppressWarnings("unchecked")
        IntegrationEvent payload = (IntegrationEvent) source.getPayload();
        result.setPayload(payload);
        result.setBrokerPosition(SimpleBrokerPosition.redis(streamKey, recordId));
        return result;
    }
}
