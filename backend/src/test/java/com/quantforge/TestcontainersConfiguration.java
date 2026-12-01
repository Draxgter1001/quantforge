package com.quantforge;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a real TimescaleDB in Docker for integration tests.
 *
 * <p>{@code @ServiceConnection} tells Spring Boot to read the container's host, port and
 * credentials and build the DataSource from them, so tests need no connection properties.
 *
 * <p>Declared as a bean, the container's lifecycle follows the Spring context. Spring's test
 * context cache reuses that context across test classes with the same configuration, so one
 * container serves the whole suite instead of one per class.
 *
 * <p>Same image as docker-compose.yml: tests run against the database that runs in production,
 * TimescaleDB functions included. {@code asCompatibleSubstituteFor("postgres")} tells
 * Testcontainers this non-"postgres" image speaks the PostgreSQL protocol.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    static final DockerImageName TIMESCALE =
            DockerImageName.parse("timescale/timescaledb:latest-pg18").asCompatibleSubstituteFor("postgres");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(TIMESCALE);
    }
}
