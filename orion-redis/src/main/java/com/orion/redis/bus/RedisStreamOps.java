package com.orion.redis.bus;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisScriptingCommands;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.lang.NonNull;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Redis Stream 工具类
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@Slf4j
public class RedisStreamOps {

    /**
     * 使用Lua脚本幂等创建消费者组
     *
     * <p>优势：
     * <ul>
     *   <li>原子性：避免并发创建时的竞态条件</li>
     *   <li>幂等性：重复调用不会报错</li>
     *   <li>自动创建Stream：使用MKSTREAM选项</li>
     * </ul>
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param groupName     消费者组名称
     * @param startId       起始消息ID（"$"表示最新，"0"表示从头开始）
     * @return true=新创建，false=已存在
     */
    public static boolean ensureConsumerGroup(@NonNull StringRedisTemplate redisTemplate,
                                              @NonNull String streamKey,
                                              @NonNull String groupName,
                                              @NonNull String startId) {
        String luaScript = """
                -- KEYS[1] = streamKey
                -- ARGV[1] = groupName
                -- ARGV[2] = startId (例如 "$" 或 "0-0")

                -- 检查Stream是否存在，以及消费者组是否存在
                local ok, groups = pcall(redis.call, 'XINFO', 'GROUPS', KEYS[1])
                if ok and groups then
                  -- Stream存在，检查组是否存在
                  for i = 1, #groups do
                    local gi = groups[i]
                    for j = 1, #gi, 2 do
                      if gi[j] == 'name' and gi[j+1] == ARGV[1] then
                        return 0 -- 组已存在
                      end
                    end
                  end
                else
                  -- Stream不存在或XINFO失败，忽略错误，后续用MKSTREAM处理
                end

                -- 创建消费者组（如果Stream不存在则自动创建）
                redis.call('XGROUP', 'CREATE', KEYS[1], ARGV[1], ARGV[2], 'MKSTREAM')

                return 1 -- 刚创建
                """;

        StringRedisSerializer serializer = StringRedisSerializer.UTF_8;
        byte[] scriptBytes = luaScript.getBytes(StandardCharsets.UTF_8);

        Long result = redisTemplate.execute((RedisCallback<Long>) connection -> {
            RedisScriptingCommands scriptingCommands = connection.scriptingCommands();
            Object evalResult = scriptingCommands.eval(
                    scriptBytes,
                    ReturnType.INTEGER,
                    1, // numKeys
                    serializer.serialize(streamKey),
                    serializer.serialize(groupName),
                    serializer.serialize(startId)
            );
            return Long.parseLong(Objects.toString(evalResult));
        });

        boolean created = result != null && result == 1L;
        if (created) {
            log.debug("消费者组创建成功 - Stream: {}, Group: {}, StartId: {}", streamKey, groupName, startId);
        } else {
            log.trace("消费者组已存在 - Stream: {}, Group: {}", streamKey, groupName);
        }
        return created;
    }

    /**
     * 简化版本：从最新消息开始创建消费者组
     */
    public static boolean ensureConsumerGroupFromLatest(@NonNull StringRedisTemplate redisTemplate,
                                                        @NonNull String streamKey,
                                                        @NonNull String groupName) {
        return ensureConsumerGroup(redisTemplate, streamKey, groupName, "$");
    }

    /**
     * 简化版本：从头开始创建消费者组
     */
    public static boolean ensureConsumerGroupFromStart(@NonNull StringRedisTemplate redisTemplate,
                                                       @NonNull String streamKey,
                                                       @NonNull String groupName) {
        return ensureConsumerGroup(redisTemplate, streamKey, groupName, "0-0");
    }

    /**
     * 发送消息到Stream
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param message       消息内容（字段-值映射）
     * @return 消息ID
     */
    public static RecordId sendMessage(@NonNull StringRedisTemplate redisTemplate,
                                       @NonNull String streamKey,
                                       @NonNull Map<String, String> message) {
        ObjectRecord<String, Map<String, String>> record = StreamRecords.objectBacked(message)
                .withStreamKey(streamKey);

        RecordId recordId = redisTemplate.opsForStream().add(record);
        log.trace("消息已发送 - Stream: {}, MessageId: {}", streamKey, recordId);
        return recordId;
    }

    /**
     * 发送单个字段的消息（简化版）
     */
    public static RecordId sendSimpleMessage(@NonNull StringRedisTemplate redisTemplate,
                                            @NonNull String streamKey,
                                            @NonNull String value) {
        return sendMessage(redisTemplate, streamKey, Map.of("payload", value));
    }

    /**
     * 读取Stream中的消息（从指定位置开始）
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param startId       起始消息ID（">":未消费的，"0-0":从头开始，具体ID:从该ID之后）
     * @param count         读取数量
     * @return 消息列表
     */
    public static List<ObjectRecord<String, String>> readMessages(@NonNull StringRedisTemplate redisTemplate,
                                                                  @NonNull String streamKey,
                                                                  @NonNull String startId,
                                                                  long count) {
        StreamReadOptions options = StreamReadOptions.empty().count(count);
        StreamOffset<String> offset = StreamOffset.create(streamKey, ReadOffset.from(startId));

        @SuppressWarnings("unchecked")
        List<ObjectRecord<String, String>> messages = (List<ObjectRecord<String, String>>)
                redisTemplate.opsForStream().read(String.class, options, offset);

        log.trace("读取消息 - Stream: {}, StartId: {}, Count: {}, Received: {}",
                streamKey, startId, count, messages != null ? messages.size() : 0);
        return messages != null ? messages : List.of();
    }

    /**
     * 消费者组方式读取消息（阻塞读取）
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param groupName     消费者组名称
     * @param consumerName  消费者名称
     * @param count         读取数量
     * @param blockTimeout  阻塞超时时间
     * @return 消息列表
     */
    public static List<ObjectRecord<String, String>> readMessagesAsConsumer(
            @NonNull StringRedisTemplate redisTemplate,
            @NonNull String streamKey,
            @NonNull String groupName,
            @NonNull String consumerName,
            long count,
            Duration blockTimeout) {

        Consumer consumer = Consumer.from(groupName, consumerName);
        StreamReadOptions options = StreamReadOptions.empty()
                .count(count)
                .block(blockTimeout);
        StreamOffset<String> offset = StreamOffset.create(streamKey, ReadOffset.lastConsumed());

        @SuppressWarnings("unchecked")
        List<ObjectRecord<String, String>> messages = (List<ObjectRecord<String, String>>)
                redisTemplate.opsForStream().read(String.class, consumer, options, offset);

        log.trace("消费者组读取消息 - Stream: {}, Group: {}, Consumer: {}, Received: {}",
                streamKey, groupName, consumerName, messages != null ? messages.size() : 0);
        return messages != null ? messages : List.of();
    }

    /**
     * 确认消息（ACK）
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param groupName     消费者组名称
     * @param recordIds     消息ID列表
     * @return 确认成功的消息数量
     */
    public static Long acknowledgeMessages(@NonNull StringRedisTemplate redisTemplate,
                                          @NonNull String streamKey,
                                          @NonNull String groupName,
                                          @NonNull RecordId... recordIds) {
        Long ackCount = redisTemplate.opsForStream().acknowledge(streamKey, groupName, recordIds);
        log.trace("消息确认 - Stream: {}, Group: {}, AckCount: {}/{}",
                streamKey, groupName, ackCount, recordIds.length);
        return ackCount;
    }

    /**
     * 删除消费者组
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param groupName     消费者组名称
     * @return 是否删除成功
     */
    public static Boolean deleteConsumerGroup(@NonNull StringRedisTemplate redisTemplate,
                                             @NonNull String streamKey,
                                             @NonNull String groupName) {
        try {
            Boolean result = redisTemplate.opsForStream().destroyGroup(streamKey, groupName);
            log.debug("消费者组删除 - Stream: {}, Group: {}, Result: {}", streamKey, groupName, result);
            return result;
        } catch (Exception e) {
            log.warn("删除消费者组失败 - Stream: {}, Group: {}, Error: {}",
                    streamKey, groupName, e.getMessage());
            return false;
        }
    }

    /**
     * 获取Stream长度
     */
    public static Long getStreamLength(@NonNull StringRedisTemplate redisTemplate,
                                      @NonNull String streamKey) {
        Long length = redisTemplate.opsForStream().size(streamKey);
        return length != null ? length : 0L;
    }

    /**
     * 删除Stream中的消息
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param recordIds     消息ID列表
     * @return 删除的消息数量
     */
    public static Long deleteMessages(@NonNull StringRedisTemplate redisTemplate,
                                     @NonNull String streamKey,
                                     @NonNull RecordId... recordIds) {
        Long deleted = redisTemplate.opsForStream().delete(streamKey, recordIds);
        log.trace("消息删除 - Stream: {}, DeleteCount: {}", streamKey, deleted);
        return deleted != null ? deleted : 0L;
    }

    /**
     * 裁剪Stream（保留最新的N条消息）
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param maxLength     保留的最大长度
     * @param approximateTrim 是否使用近似裁剪（性能更好）
     * @return 删除的消息数量
     */
    public static Long trimStream(@NonNull StringRedisTemplate redisTemplate,
                                  @NonNull String streamKey,
                                  long maxLength,
                                  boolean approximateTrim) {
        Long trimmed = redisTemplate.opsForStream().trim(streamKey, maxLength, approximateTrim);
        log.debug("Stream裁剪 - Stream: {}, MaxLength: {}, Trimmed: {}", streamKey, maxLength, trimmed);
        return trimmed != null ? trimmed : 0L;
    }

    /**
     * 获取待确认消息（Pending）信息
     *
     * @param redisTemplate Redis模板
     * @param streamKey     Stream键名
     * @param groupName     消费者组名称
     * @return 待确认消息摘要信息
     */
    public static PendingMessagesSummary getPendingSummary(@NonNull StringRedisTemplate redisTemplate,
                                                          @NonNull String streamKey,
                                                          @NonNull String groupName) {
        PendingMessagesSummary summary = redisTemplate.opsForStream()
                .pending(streamKey, groupName);
        log.trace("待确认消息摘要 - Stream: {}, Group: {}, TotalPending: {}",
                streamKey, groupName, summary != null ? summary.getTotalPendingMessages() : 0);
        return summary;
    }


    /**
     * 检查Stream是否存在
     */
    public static boolean streamExists(@NonNull StringRedisTemplate redisTemplate,
                                      @NonNull String streamKey) {
        return redisTemplate.hasKey(streamKey);
    }

    /**
     * 获取Stream的消费者组数量
     */
    public static int getConsumerGroupCount(@NonNull StringRedisTemplate redisTemplate,
                                           @NonNull String streamKey) {
        try {
            StreamInfo.XInfoGroups groups = redisTemplate.opsForStream().groups(streamKey);
            return groups.size();
        } catch (Exception e) {
            log.debug("获取消费者组数量失败 - Stream: {}, Error: {}", streamKey, e.getMessage());
            return 0;
        }
    }
}