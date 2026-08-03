package com.orion.core.uid.policy;

import com.orion.core.uid.IdGenerator;
import org.apache.commons.lang3.RandomUtils;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Snowflake ID 生成器，设计灵感来自 Twitter。
 *
 * @link https://developer.twitter.com/en/docs/basics/twitter-ids
 * 本类保持为纯 Java 类，不依赖任何框架或其他业务包。
 * <p>
 * Java long 类型共 64 位。
 * |-- 1 位未使用 --|-- 41 位毫秒时间戳 --|-- 12 位 worker ID --|-- 10 位序列号 --|
 * <p>
 * 本类中的所有时间戳均以毫秒为单位。
 */
public class SnowflakeIdGenerator implements IdGenerator {

    /**
     * 时间戳起点为 2020 年 1 月 1 日 1:01:01。
     */
    private static final long EPOCH = 1577840461000L;

    /**
     * worker ID 占 12 位。
     */
    private static final long WORKER_ID_BITS = 12L;

    /**
     * 序列号占 10 位。
     */
    private static final long SEQUENCE_BITS = 10L;

    /**
     * 用于序列号位运算的掩码。
     */
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;

    /**
     * worker ID 的左移位数。
     */
    private static final long WORKER_ID_LEFT_SHIFT_BITS = SEQUENCE_BITS;

    /**
     * 时间戳的左移位数。
     */
    private static final long TIMESTAMP_LEFT_SHIFT_BITS = WORKER_ID_LEFT_SHIFT_BITS + WORKER_ID_BITS;

    /**
     * worker ID 的最大允许值。
     */
    private static final long WORKER_ID_MAX_VALUE = (1L << WORKER_ID_BITS) - 1;

    /**
     * 机器时间可能回拨；回拨不超过 10 毫秒时等待时钟追上。
     */
    private static final int MAX_TIMESTAMP_BACKWARDS_TO_WAIT = 10;
    private static final SnowflakeIdGenerator INSTANCE = new SnowflakeIdGenerator(getWorkerId());
    private final long WORKER_ID;
    private long sequence;
    private long lastTimestamp = -1L;

    private SnowflakeIdGenerator(long workerId) {
        if (workerId > WORKER_ID_MAX_VALUE || workerId < 1) {
            throw new IllegalArgumentException(String.format("worker id can't be greater than %d or less than 1", WORKER_ID_MAX_VALUE));
        }
        this.WORKER_ID = workerId;
    }

    public static SnowflakeIdGenerator getInstance() {
        return INSTANCE;
    }

    /**
     * 返回唯一的 worker ID。
     * 取 IP 地址的低 12 位作为 worker ID。
     * 这是较弱的方案：依赖网络配置，且未考虑端口。
     *
     * @return 12 bits value
     */
    private static long getWorkerId() {
        try {
            String[] ips = InetAddress.getLocalHost().getHostAddress().split("\\.");
            if (ips.length <= 1) {
                return RandomUtils.secure().randomLong(1, 1000);//没有联网时无法获取ip,返回1-1000之间的随机数
            }

            // 第三段（IP 地址的第 17～24 位，共 8 位）。
            long subnet = Long.parseLong(ips[2]);
            // 第四段（IP 地址的第 25～32 位，共 8 位）。
            long machine = Long.parseLong(ips[3]);
            // 子网段取低 4 位。
            return (subnet & 0b00001111) << 8 | machine;
        } catch (UnknownHostException e) {
            throw new IllegalStateException("Cannot get worker ID.", e);
        }
    }

    public static String newSnowflakeId() {
        return SnowflakeIdGenerator.getInstance().generateAsString();
    }

    public long generate() {
        return SnowflakeIdGenerator.getInstance().getNextId();
    }

    private synchronized long getNextId() {
        long currentTimestamp = getCurrentTimestamp();
        // 时钟回拨时等待恢复。
        if (tolerateTimestampBackwardsIfNeed(currentTimestamp)) {
            currentTimestamp = getCurrentTimestamp();
        }
        // 当前时间戳与上次相同时，尝试增加序列号。
        if (lastTimestamp == currentTimestamp) {
            if (sequenceIncreaseIfReachLimitReset()) {
                currentTimestamp = waitUntilNextTime(currentTimestamp);
            }
        } else {// 进入新的时间戳，重置序列号。
            sequence = 0L;
        }
        lastTimestamp = currentTimestamp;
        return ((currentTimestamp - EPOCH) << TIMESTAMP_LEFT_SHIFT_BITS)
               | (WORKER_ID << WORKER_ID_LEFT_SHIFT_BITS)
               | sequence;
    }

    private boolean tolerateTimestampBackwardsIfNeed(long curTimestamp) {
        if (lastTimestamp <= curTimestamp) {
            return false;
        }
        long timeDifference = lastTimestamp - curTimestamp;
        if (timeDifference < MAX_TIMESTAMP_BACKWARDS_TO_WAIT) {
            waitUntilNextTime(lastTimestamp);
        } else {
            throw new RuntimeException("machine clock moved backward too much");
        }
        return true;
    }

    private boolean sequenceIncreaseIfReachLimitReset() {
        return 0L == (sequence = (sequence + 1) & SEQUENCE_MASK);
    }

    private long waitUntilNextTime(long timestampToContinue) {
        long timestamp;
        do {
            timestamp = getCurrentTimestamp();
        } while (timestamp <= timestampToContinue);
        return timestamp;
    }

    private long getCurrentTimestamp() {
        return System.currentTimeMillis();
    }
}
