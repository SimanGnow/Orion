package com.orion.event.codec.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;

import java.time.Instant;
import java.util.Optional;

public class GsonEventJsonCodec implements EventJsonCodec, TreeEventJsonCodec {

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .registerTypeAdapter(Instant.class,
                    (JsonSerializer<Instant>) (src, type, context) -> new JsonPrimitive(src.toString()))
            .registerTypeAdapter(Instant.class,
                    (JsonDeserializer<Instant>) (json, type, context) -> Instant.parse(json.getAsString()))
            .setDateFormat("yyyy-MM-dd HH:mm:ss")
            .create();

    private final EventUpgraderFactory upgraderFactory;
    private final EventTypeRegistry registry;

    public GsonEventJsonCodec() {
        this(null, null);
    }

    public GsonEventJsonCodec(EventUpgraderFactory upgraderFactory, EventTypeRegistry registry) {
        this.upgraderFactory = upgraderFactory;
        this.registry = registry;
    }

    @Override
    public String encode(Object event) {
        return GSON.toJson(event);
    }

    @Override
    public <T> T decode(String json, Class<T> type) {
        return GSON.fromJson(json, type);
    }

    @Override
    public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
        String upgraded = json;
        if (upgraderFactory != null) {
            Optional<EventUpgrader> upgrader = upgraderFactory.findUpgrader(eventType, fromVersion, toVersion);
            if (upgrader.isPresent()) {
                upgraded = upgrader.get().upgrade(json);
            }
        }
        if (registry == null) {
            throw new IllegalStateException("EventTypeRegistry 缺失，无法 decodeWithUpgrade eventType=" + eventType);
        }
        Class<?> type = registry.resolve(eventType, toVersion);
        return GSON.fromJson(upgraded, type);
    }

    @Override
    public Object decodeToLatest(String json, String eventType, int fromVersion) {
        if (registry == null) {
            throw new IllegalStateException("EventTypeRegistry 缺失，无法 decodeToLatest eventType=" + eventType);
        }
        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead(eventType, fromVersion, json);
        return GSON.fromJson(resolved.json(), resolved.type());
    }

    @Override
    public Object decodeToLatest(JsonElement payload, String eventType, int fromVersion) {
        if (registry == null) {
            throw new IllegalStateException("EventTypeRegistry 缺失，无法 decodeToLatest eventType=" + eventType);
        }
        int targetVersion = registry.latestVersion(eventType).orElse(fromVersion);
        if (targetVersion <= fromVersion) {
            Class<?> type = registry.resolve(eventType, targetVersion);
            return GSON.fromJson(payload, type);
        }
        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead(eventType, fromVersion, payload.toString());
        return GSON.fromJson(resolved.json(), resolved.type());
    }
}
