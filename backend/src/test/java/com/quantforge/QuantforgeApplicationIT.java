package com.quantforge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Smoke test: the whole application context starts against a real database.
 *
 * <p>Starting it proves a lot at once: every bean wires up, the configuration binds and
 * validates, Flyway applies all migrations, and Hibernate's {@code ddl-auto: validate} accepts
 * the schema. It's the cheapest test that catches the most "it doesn't even start" bugs.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class QuantforgeApplicationIT {

    @Autowired
    JdbcClient jdbc;

    @Test
    void migrationsCreateTheBarHypertable() {
        Integer hypertables = jdbc.sql("""
                        SELECT count(*) FROM timescaledb_information.hypertables
                         WHERE hypertable_name = 'price_bar'
                        """)
                .query(Integer.class)
                .single();

        assertThat(hypertables).isEqualTo(1);
    }
}
