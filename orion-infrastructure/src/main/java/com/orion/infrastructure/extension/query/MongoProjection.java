package com.orion.infrastructure.extension.query;

import org.springframework.data.mongodb.core.query.Field;
import org.springframework.data.mongodb.core.query.Query;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Simple projection with include/exclude fields for Mongo queries.
 */
public class MongoProjection {
    private final Set<String> include = new LinkedHashSet<>();
    private final Set<String> exclude = new LinkedHashSet<>();

    public static MongoProjection create() {
        return new MongoProjection();
    }

    public MongoProjection include(String... fields) {
        if (fields != null) {
            for (String f : fields) {
                if (f != null && !f.isBlank()) {
                    include.add(f);
                }
            }
        }
        return this;
    }

    public MongoProjection exclude(String... fields) {
        if (fields != null) {
            for (String f : fields) {
                if (f != null && !f.isBlank()) {
                    exclude.add(f);
                }
            }
        }
        return this;
    }

    public boolean isEmpty() {
        return include.isEmpty() && exclude.isEmpty();
    }

    void applyTo(Query query) {
        if (isEmpty()) return;
        Field fields = query.fields();
        include.forEach(fields::include);
        exclude.forEach(fields::exclude);
    }
}

