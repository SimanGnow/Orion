package com.orion.core.uid.policy;

import com.orion.core.uid.IdGenerator;
import jakarta.annotation.Nonnull;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.UUID;

/**
 * UUID生成器，基于UUID生成Base64格式的唯一ID
 * 实现IdGenerator接口，提供长整型和字符串格式的ID生成
 */
public class UuidGenerator implements IdGenerator {
    private static final Base64.Encoder encoder = Base64.getUrlEncoder();
    private static final UuidGenerator INSTANCE = new UuidGenerator();

    private UuidGenerator() {
        // 私有构造函数，使用单例模式
    }

    /**
     * 获取UuidGenerator实例
     * @return UuidGenerator实例
     */
    public static UuidGenerator getInstance() {
        return INSTANCE;
    }

    @Override
    public long generate() {
        throw new UnsupportedOperationException("UuidGenerator does not support the generation of long IDs!");
    }

    /**
     * 生成短UUID字符串
     * 将UUID转换为22位长度的Base64编码字符串
     * @return 22位长度的Base64编码UUID字符串
     */
    @Nonnull
    @Override
    public String generateAsString() {
        UUID uuid = UUID.randomUUID();
        byte[] src = ByteBuffer.wrap(new byte[16])
                .putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits())
                .array();
        return encoder.encodeToString(src).substring(0, 22);
    }

    /**
     * 生成短UUID字符串
     * 将UUID转换为22位长度的Base64编码字符串
     * @return 22位长度的Base64编码UUID字符串
     */
    public static String newShortUuid() {
        return UuidGenerator.getInstance().generateAsString();
    }
}
