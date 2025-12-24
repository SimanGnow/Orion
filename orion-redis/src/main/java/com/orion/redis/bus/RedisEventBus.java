package com.orion.redis.bus;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.util.JsonUtil;
import com.orion.infrastructure.event.service.OutboxEventService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Slf4j
public class RedisEventBus implements IntegrationEventBus {
    private static final String STREAM_KEY_PREFIX = "event:stream:";

    private final StringRedisTemplate stringRedisTemplate;
    private final OutboxEventService outboxEventService;

    public RedisEventBus(StringRedisTemplate stringRedisTemplate,
                         OutboxEventService outboxEventService) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.outboxEventService = outboxEventService;
    }

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        try {
            if (!outboxEventService.markAsPreparedByEventId(event.getEventId())) {
                log.debug("Integration event already processed, eventId={}, topic={}",
                        event.getEventId(), event.getPayload().getTopic());
                return CompletableFuture.completedFuture(event.getEventId());
            }

            String eventStr = JsonUtil.toJSONString(event);
            String key = STREAM_KEY_PREFIX + event.getPayload().getTopic();
            ObjectRecord<String, String> record = StreamRecords.newRecord()
                    .ofObject(eventStr)
                    .withStreamKey(key);
            stringRedisTemplate.opsForStream().add(record);

            outboxEventService.markSucceedByEventId(event.getEventId());
            return CompletableFuture.completedFuture(event.getEventId());
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            outboxEventService.markFailedByEventId(event.getEventId(), msg);
            return CompletableFuture.failedFuture(t);
        }
    }

    @Override
    public CompletableFuture<Void> publish(Collection<? extends IntegrationEventData<?>> events) {
        if (events == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Integration events cannot be null"));
        }

        return CompletableFuture.supplyAsync(() -> {
            List<CompletableFuture<String>> futures = new ArrayList<>();
            for (IntegrationEventData<?> event : events) {
                futures.add(publish(event));
            }

            CompletableFuture<Void> allOf = CompletableFuture.allOf(
                    futures.toArray(new CompletableFuture[0]));
            try {
                allOf.join();
                return null;
            } catch (CompletionException e) {
                log.error("Failed to publish some integration events", e);
                throw e;
            }
        });
    }
}
