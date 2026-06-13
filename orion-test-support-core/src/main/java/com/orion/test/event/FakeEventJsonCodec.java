package com.orion.test.event;

import com.orion.core.kit.GsonKit;

import java.util.Map;

/**
 * 测试用「假」事件 JSON codec：把事件 JSON 解码为 {@code Map}（验证升级链端到端，不引入生产 codec）。
 *
 * <p>P2-5 用它验证「v1 旧 JSON 经升级链变 v2 后可被成功解析」；生产 {@code EventJsonCodec}
 * 由 P2-8 引入并接入真实反序列化。本类仅依赖 {@code orion-core} 的 {@link GsonKit}，无 JPA/Redis。</p>
 */
public final class FakeEventJsonCodec {

    /** 解码事件 JSON 为属性 Map。 */
    public Map<String, Object> decode(String json) {
        return GsonKit.fromJsonMap(json, String.class, Object.class);
    }

    /** 编码属性 Map 为 JSON。 */
    public String encode(Map<String, Object> attributes) {
        return GsonKit.toJson(attributes);
    }
}
