//package com.orion.starter.autoconfigure;
//
//import com.orion.core.event.data.IntegrationEventData;
//import com.orion.core.util.JsonUtil;
//import com.orion.infrastructure.event.integration.IntegrationEventHandlerInvoker;
//import com.orion.infrastructure.event.integration.TopicRegistry;
//import lombok.RequiredArgsConstructor;
//import lombok.extern.slf4j.Slf4j;
//import org.springframework.beans.factory.annotation.Value;
//import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
//import org.springframework.context.annotation.Bean;
//import org.springframework.context.annotation.Configuration;
//import org.springframework.core.task.SimpleAsyncTaskExecutor;
//import org.springframework.data.redis.connection.RedisConnectionFactory;
//import org.springframework.data.redis.connection.RedisScriptingCommands;
//import org.springframework.data.redis.connection.ReturnType;
//import org.springframework.data.redis.connection.stream.ObjectRecord;
//import org.springframework.data.redis.core.RedisCallback;
//import org.springframework.data.redis.core.StringRedisTemplate;
//import org.springframework.data.redis.serializer.StringRedisSerializer;
//import org.springframework.data.redis.stream.StreamMessageListenerContainer;
//import org.springframework.lang.NonNull;
//import org.springframework.util.ErrorHandler;
//
//import java.nio.charset.StandardCharsets;
//import java.time.Duration;
//import java.util.Objects;
//
//import static org.springframework.data.redis.connection.stream.Consumer.from;
//import static org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed;
//import static org.springframework.data.redis.connection.stream.StreamOffset.create;
//
//@Slf4j
//@Configuration
//@ConditionalOnProperty(name = "aurora.redis.stream.enabled", havingValue = "true", matchIfMissing = true)
//@RequiredArgsConstructor
//public class RedisStreamConsumerConfig {
//    private final StringRedisTemplate redisTemplate;
//    private final TopicRegistry topicRegistry;
//    private final IntegrationEventHandlerInvoker integrationEventHandlerInvoker;
//    @Value("${spring.application.name}")
//    private String serviceName;
//
//    private static final String STREAM_KEY_PREFIX = "event:stream:";
//    private static final String CONSUMER_GROUP_PREFIX = "consumer:group:";
//
//    @Bean
//    public StreamMessageListenerContainer<String, ObjectRecord<String, String>> listenerContainer(RedisConnectionFactory factory) {
//        var options = StreamMessageListenerContainer.StreamMessageListenerContainerOptions
//                .builder()
//                .batchSize(20)
//                .executor(new SimpleAsyncTaskExecutor("aurora-integration-event-"))
//                .targetType(String.class)
//                .errorHandler(new StreamErrorHandler())
//                .pollTimeout(Duration.ofSeconds(1))
//                .build();
//
//        var container = StreamMessageListenerContainer.create(factory, options);
//
//        topicRegistry.getTopics().forEach(topic -> {
//            String streamKey = STREAM_KEY_PREFIX + topic;
//            String consumerGroup = CONSUMER_GROUP_PREFIX + serviceName;
//            String consumerName = serviceName + "-" + topic;
//
//            // 确保消费者组存在（若 Stream 不存在则先初始化一条记录，再以 latest($) 位置创建 Group，避免初始化消息被消费）
//            ensureConsumerGroupExists(streamKey, consumerGroup);
//
//            container.receiveAutoAck(
//                    from(consumerGroup, consumerName),
//                    create(streamKey,  lastConsumed()),
//                    message -> {
//                        String jsonValue = message.getValue();
//                        IntegrationEventData<?> integrationEventData = JsonUtil.parseObject(jsonValue, IntegrationEventData.class);
//                        try {
//                            integrationEventHandlerInvoker.handle(integrationEventData);
//                        } catch (Throwable t) {
//                            log.error("集成事件消费失败 Topic:[{}] EventId:{}", integrationEventData.getTopic(), integrationEventData.getEventId(), t);
//                        }
//                    });
//        });
//
//        container.start();
//
//        return container;
//    }
//
//    private void ensureConsumerGroupExists(String streamKey, String consumerGroup) {
//        boolean created = ensureGroupByLua(redisTemplate, streamKey, consumerGroup, "$");
//        if (created) {
//            log.info("创建消费者组:[{}] [latest=$] StreamKey:[{}]", consumerGroup, streamKey);
//        } else {
//            log.info("消费者组已存在(幂等)，跳过创建。ConsumerGroup:[{}] StreamKey:[{}]", consumerGroup, streamKey);
//        }
//    }
//
//    public static boolean ensureGroupByLua(StringRedisTemplate redisTemplate,
//                                           String streamKey, String groupName,
//                                           String id) {
//        String LUA = """
//                -- KEYS[1] = streamKey
//                -- ARGV[1] = groupName
//                -- ARGV[2] = id (例如 "$" 或 "0-0")
//                local ok, groups = pcall(redis.call, 'XINFO', 'GROUPS', KEYS[1])
//                if ok and groups then
//                  for i = 1, #groups do
//                    local gi = groups[i]
//                    for j = 1, #gi, 2 do
//                      if gi[j] == 'name' and gi[j+1] == ARGV[1] then
//                        return 0 -- 已存在，幂等成功
//                      end
//                    end
//                  end
//                else
//                  -- XINFO GROUPS 在流不存在时会报错，这里忽略，后面用 MKSTREAM 兜底
//                end
//
//                redis.call('XGROUP', 'CREATE', KEYS[1], ARGV[1], ARGV[2], 'MKSTREAM')
//
//                return 1 -- 刚创建
//        """;
//
//        StringRedisSerializer s = StringRedisSerializer.UTF_8;
//
//        byte[] script = LUA.getBytes(StandardCharsets.UTF_8);
//
//        // 关键点：直接使用 connection.eval(...) -> 走 EVAL，不走 EVALSHA
//        Long ret = redisTemplate.execute((RedisCallback<Long>) conn -> {
//            RedisScriptingCommands sc = conn.scriptingCommands();
//            Object r = sc.eval(
//                    script,
//                    ReturnType.INTEGER,
//                    1, // numKeys
//                    s.serialize(streamKey),                    // KEYS[1]
//                    s.serialize(groupName),                    // ARGV[1]
//                    s.serialize(id == null ? "$" : id)         // ARGV[2]
//            );
//            return Long.parseLong(Objects.toString(r));
//        });
//
//        return ret != null && ret == 1L;
//    }
//
//    @Slf4j
//    private static class StreamErrorHandler implements ErrorHandler {
//        @Override
//        public void handleError(@NonNull Throwable t) {
//            log.error(t.getMessage(), t);
//        }
//    }
//
//
//    // 保留占位符，若后续需要区分初始化消息，可使用固定字符串 "__init__"，并确保 Group 以 latest($) 创建，避免被消费
//}
