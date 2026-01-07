package com.orion.core.uid;

import com.orion.core.constans.Ids;
import com.orion.core.uid.policy.SnowflakeIdGenerator;
import com.orion.core.uid.policy.UuidGenerator;

import java.util.HashMap;
import java.util.Map;

public class IdGenerateService {
    private final static Map<Ids, IdGenerator> idGeneratorMap = new HashMap<>(8);

    static {
        idGeneratorMap.put(Ids.SnowFlake, SnowflakeIdGenerator.getInstance());
        idGeneratorMap.put(Ids.Uuid, UuidGenerator.getInstance());
    }

    private static IdGenerator get(Ids id) {
        IdGenerator generator = idGeneratorMap.get(id);
        if (generator == null) {
            throw new IllegalArgumentException("Unknown ID type: " + id);
        }
        return generator;
    }

    public static String generateAsString(Ids id) {
        return get(id).generateAsString();
    }

    public static long generate(Ids id) {
        return get(id).generate();
    }
}
