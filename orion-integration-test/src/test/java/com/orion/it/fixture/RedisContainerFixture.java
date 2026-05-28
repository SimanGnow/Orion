package com.orion.it.fixture;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import redis.clients.jedis.Jedis;

public final class RedisContainerFixture {

    public static final int REDIS_PORT = 6379;

    private static final DockerImageName REDIS_IMAGE = DockerImageName.parse("redis:7.2-alpine");

    private RedisContainerFixture() {
    }

    public static GenericContainer<?> newContainer() {
        return new GenericContainer<>(REDIS_IMAGE)
                .withExposedPorts(REDIS_PORT)
                .withReuse(true);
    }

    public static Jedis newClient(GenericContainer<?> redis) {
        return new Jedis(redis.getHost(), redis.getMappedPort(REDIS_PORT));
    }
}
