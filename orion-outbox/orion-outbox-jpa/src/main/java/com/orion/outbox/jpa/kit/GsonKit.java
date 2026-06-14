package com.orion.outbox.jpa.kit;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Gson 工具类。
 *
 * <p>P2-8：由 {@code com.orion.core.kit} 迁入本模块——`orion-core` 移除 Gson 依赖（验收 ①），
 * 持久化侧（outbox-jpa / orion-jpa 实体）的 JSON 序列化沿用本工具（重定位后字节格式不变）；
 * 事件总线侧（event-bus-redis）改用 {@code EventJsonCodec} 抽象自持 Gson。</p>
 *
 * @author simanOne
 * @since 2026/1/06
 */
public class GsonKit {

    private GsonKit() {}

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .registerTypeAdapter(Instant.class, (JsonSerializer<Instant>) (src, type, ctx) -> new JsonPrimitive(src.toString()))
            .registerTypeAdapter(Instant.class, (JsonDeserializer<Instant>) (json, type, ctx) ->
                    Instant.parse(json.getAsString()))
            .setDateFormat("yyyy-MM-dd HH:mm:ss")
            .create();

    /** Pretty Gson：用于日志/调试输出 */
    private static final Gson PRETTY_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .setDateFormat("yyyy-MM-dd HH:mm:ss")
            .create();

    /** 序列化对象为 JSON 字符串 */
    public static String toJson(Object src) {
        return GSON.toJson(src);
    }

    /** 序列化对象为 Pretty JSON 字符串 */
    public static String toJsonPretty(Object src) {
        return PRETTY_GSON.toJson(src);
    }

    /** 反序列化（Class） */
    public static <T> T fromJson(String json, Class<T> classOfT) {
        return GSON.fromJson(json, classOfT);
    }

    /** 反序列化（Type），用于泛型 */
    public static <T> T  fromJson(String json, Type typeOfT) {
        return GSON.fromJson(json, typeOfT);
    }


    /** 反序列化为特定的 cls 的 ArrayList */
    public static <T> ArrayList<T> fromJsonList(String json, Class<T> classOfT) {
        Type type = TypeToken.getParameterized(ArrayList.class, classOfT).getType();
        return GSON.fromJson(json, type);
    }

    /** 反序列化为特定的 cls 的 HashMap */
    public static <K, V> HashMap<K, V> fromJsonMap(String json, Class<K> keyClass, Class<V> valueClass) {
        Type type = TypeToken.getParameterized(HashMap.class, keyClass, valueClass).getType();
        return GSON.fromJson(json, type);
    }
}
