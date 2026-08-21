package com.orion.event.codec.gson;

import com.google.gson.JsonElement;

interface TreeEventJsonCodec {

    Object decodeToLatest(JsonElement payload, String eventType, int fromVersion);
}
