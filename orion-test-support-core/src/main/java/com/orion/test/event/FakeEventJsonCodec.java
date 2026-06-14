package com.orion.test.event;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.Map;

/**
 * 测试用「假」事件 JSON codec：把事件 JSON 解码为 {@code Map}（验证升级链端到端，不引入生产 codec）。
 *
 * <p>P2-5 用它验证「v1 旧 JSON 经升级链变 v2 后可被成功解析」；生产 {@code EventJsonCodec}
 * 由 P2-8 引入（`GsonEventJsonCodec` 在 event-bus-redis）。P2-8 起 `orion-core` 移除 Gson，本测试支撑类
 * 自带 Gson（test-support 库允许），不再依赖 `orion-core` 的 GsonKit。</p>
 */
public final class FakeEventJsonCodec {

    private static final Gson GSON = new Gson();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {
    }.getType();

    /** 解码事件 JSON 为属性 Map。 */
    public Map<String, Object> decode(String json) {
        return GSON.fromJson(json, MAP_TYPE);
    }

    /** 编码属性 Map 为 JSON。 */
    public String encode(Map<String, Object> attributes) {
        return GSON.toJson(attributes);
    }
}
