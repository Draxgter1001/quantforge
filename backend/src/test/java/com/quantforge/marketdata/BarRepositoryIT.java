package com.quantforge.marketdata;

import static com.quantforge.marketdata.TestBars.AAPL;
import static com.quantforge.marketdata.TestBars.bar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.quantforge.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the bar store against real TimescaleDB.
 *
 * <p>{@code @Transactional} on a test class makes Spring roll back each test's transaction at
 * the end, so every test starts from an empty table and tests can't affect each other.
 *
 * <p>The tests go through the {@link BarRepository} interface, not the JDBC class: they
 * check behaviour (what callers rely on), so the implementation can be rewritten freely.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BarRepositoryIT {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");
    private static final Instant T1 = T0.plusSeconds(60);
    private static final Instant T2 = T0.plusSeconds(120);

    @Autowired
    BarRepository repository;

    @Autowired
    JdbcClient jdbc;

    @Test
    void savesAndReadsBackBarsInTimeOrder() {
        repository.saveAll(List.of(bar(T2, "102"), bar(T0, "100"), bar(T1, "101")));

        List<Bar> found = repository.find(AAPL, Timeframe.M1, DataFeed.IEX, T0, T2.plusSeconds(60));

        assertThat(found).extracting(Bar::openTime).containsExactly(T0, T1, T2);
        assertThat(found.getFirst().close()).isEqualByComparingTo("100");
    }

    @Test
    void rangeIsHalfOpen() {
        repository.saveAll(List.of(bar(T0, "100"), bar(T1, "101"), bar(T2, "102")));

        // [T0, T2) includes T0 and T1 but excludes the bar that starts exactly at T2.
        assertThat(repository.find(AAPL, Timeframe.M1, DataFeed.IEX, T0, T2))
                .extracting(Bar::openTime)
                .containsExactly(T0, T1);
    }

    @Test
    void savingTheSameBarsTwiceIsIdempotent() {
        List<Bar> bars = List.of(bar(T0, "100"), bar(T1, "101"));

        repository.saveAll(bars);
        repository.saveAll(bars); // e.g. a retried ingestion job

        assertThat(countBars()).isEqualTo(2);
    }

    @Test
    void aCorrectedBarOverwritesTheStoredOne() {
        repository.saveAll(List.of(bar(T0, "100")));
        repository.saveAll(List.of(bar(T0, "100.25"))); // the vendor corrected the price

        assertThat(repository.find(AAPL, Timeframe.M1, DataFeed.IEX, T0, T1))
                .singleElement()
                .satisfies(b -> assertThat(b.close()).isEqualByComparingTo("100.25"));
        assertThat(countBars()).isEqualTo(1);
    }

    @Test
    void feedsAreSeparateSeries() {
        repository.saveAll(List.of(bar(T0, "100")));

        assertThat(repository.find(AAPL, Timeframe.M1, DataFeed.SIP, T0, T1)).isEmpty();
    }

    @Test
    void latestOpenTimeSupportsResumableBackfill() {
        assertThat(repository.latestOpenTime(AAPL, Timeframe.M1, DataFeed.IEX)).isEmpty();

        repository.saveAll(List.of(bar(T0, "100"), bar(T2, "102")));

        assertThat(repository.latestOpenTime(AAPL, Timeframe.M1, DataFeed.IEX)).contains(T2);
    }

    @Test
    void databaseRejectsInconsistentBarsEvenWhenTheDomainIsBypassed() {
        // Defence in depth: raw SQL skips the Bar constructor, but the CHECK constraint holds.
        jdbc.sql("INSERT INTO instrument (symbol) VALUES ('MSFT')").update();

        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO price_bar (instrument_id, timeframe, feed, ts, open, high, low, close, volume)
                        SELECT id, 'M1', 'IEX', now(), 100, 99, 98, 100, 10 FROM instrument WHERE symbol = 'MSFT'
                        """).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private long countBars() {
        return jdbc.sql("SELECT count(*) FROM price_bar").query(Long.class).single();
    }
}
