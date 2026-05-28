package com.orion.it.fixture;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

public final class MySqlContainerFixture {

    private static final DockerImageName MYSQL_IMAGE = DockerImageName.parse("mysql:8.4.0");

    private MySqlContainerFixture() {
    }

    public static MySQLContainer newContainer() {
        return new MySQLContainer(MYSQL_IMAGE)
                .withDatabaseName("orion_it")
                .withUsername("orion")
                .withPassword("orion")
                .withReuse(true);
    }
}
