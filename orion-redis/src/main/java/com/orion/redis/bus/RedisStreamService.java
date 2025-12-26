package com.orion.redis.bus;

import lombok.AllArgsConstructor;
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
import java.util.HashMap;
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
@AllArgsConstructor
public class RedisStreamService {
    private final StringRedisTemplate redisTemplate;

    public void addGroup(String streamName, String groupName){
        redisTemplate.opsForStream().createGroup(streamName,groupName);
    }

    public Boolean hasKey(String key){
        if(Objects.isNull(key)){
            return false;
        }else{
            return redisTemplate.hasKey(key);
        }

    }

    public void del(String key, RecordId recordIds){
        redisTemplate.opsForStream().delete(key,recordIds);
    }

    public void streamBindingGroup(String streamKey, String group){
        boolean hasKey = hasKey(streamKey);
        if(!hasKey){
            RecordId recordId = sendMessage(streamKey, "init");
            addGroup(streamKey, group);
            del(streamKey, recordId);
            log.info("初始化 Stream - streamKey: {} group: {}", streamKey, group);
        }
    }

    public RecordId sendMessage(String streamKey, String message) {
        ObjectRecord<String, String> record = StreamRecords.objectBacked(message)
                .withStreamKey(streamKey);

        RecordId recordId = redisTemplate.opsForStream().add(record);
        log.trace("消息已发送 - Stream: {}, MessageId: {}", streamKey, recordId);
        return recordId;
    }

}