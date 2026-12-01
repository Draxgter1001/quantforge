package com.quantforge.marketdata.internal;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.BarRepository;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.Timeframe;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC implementation of {@link BarRepository}.
 *
 * <p><b>Why JDBC, not JPA, for bars?</b> Bars are immutable, high-volume rows. JPA would track
 * every loaded bar in the persistence context (memory) and dirty-check each one on flush
 * (CPU), and that bookkeeping buys nothing for data we never edit. Plain SQL also gives direct
 * access to PostgreSQL features: {@code ON CONFLICT} upserts now, TimescaleDB functions later.
 *
 * <p><b>Why in an {@code internal} package and package-private?</b> Only the
 * {@link BarRepository} interface is the module's public API. Other modules can't reference this
 * class, so it can be rewritten (jOOQ, COPY-based bulk loading) without touching them.
 * Spring can still instantiate it: component scanning doesn't require public classes.
 *
 * <p>Two Spring JDBC APIs are used: {@link JdbcClient} (fluent, for single statements) and
 * {@link NamedParameterJdbcTemplate} (for batches, which {@code JdbcClient} doesn't offer).
 */
@Repository
class JdbcBarRepository implements BarRepository {

    private static final String UPSERT_INSTRUMENT = """
            INSERT INTO instrument (symbol) VALUES (:symbol)
            ON CONFLICT (symbol) DO NOTHING
            """;

    /*
     * Upsert. On a key clash, overwrite only when a value actually changed: vendors sometimes
     * correct historical bars (late trade reports), and we want the latest truth. The WHERE
     * clause skips no-op updates, so re-ingesting unchanged data writes nothing (no dead tuples
     * for VACUUM to clean up, no WAL churn).
     */
    private static final String UPSERT_BAR = """
            INSERT INTO price_bar (instrument_id, timeframe, feed, ts, open, high, low, close, volume)
            VALUES (:instrumentId, :timeframe, :feed, :ts, :open, :high, :low, :close, :volume)
            ON CONFLICT (instrument_id, timeframe, feed, ts) DO UPDATE
               SET open = EXCLUDED.open, high = EXCLUDED.high, low = EXCLUDED.low,
                   close = EXCLUDED.close, volume = EXCLUDED.volume
             WHERE (price_bar.open, price_bar.high, price_bar.low, price_bar.close, price_bar.volume)
                   IS DISTINCT FROM
                   (EXCLUDED.open, EXCLUDED.high, EXCLUDED.low, EXCLUDED.close, EXCLUDED.volume)
            """;

    private static final String FIND_RANGE = """
            SELECT i.symbol, b.timeframe, b.feed, b.ts, b.open, b.high, b.low, b.close, b.volume
              FROM price_bar b
              JOIN instrument i ON i.id = b.instrument_id
             WHERE i.symbol = :symbol AND b.timeframe = :timeframe AND b.feed = :feed
               AND b.ts >= :from AND b.ts < :to
             ORDER BY b.ts
            """;

    // ORDER BY ... DESC LIMIT 1 rather than max(): it returns no row (not a NULL row) when the
    // series is empty, and the planner reads the newest chunk's index backwards and stops.
    private static final String LATEST = """
            SELECT b.ts
              FROM price_bar b
              JOIN instrument i ON i.id = b.instrument_id
             WHERE i.symbol = :symbol AND b.timeframe = :timeframe AND b.feed = :feed
             ORDER BY b.ts DESC
             LIMIT 1
            """;

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate batchJdbc;

    // Constructor injection: dependencies are explicit, final, and the class is trivial to
    // construct in a test without Spring. (Field injection with @Autowired hides all of that.)
    JdbcBarRepository(JdbcClient jdbc, NamedParameterJdbcTemplate batchJdbc) {
        this.jdbc = jdbc;
        this.batchJdbc = batchJdbc;
    }

    /**
     * One transaction for the whole batch: either every bar lands or none does, so a crash
     * halfway never leaves a partially written series behind.
     */
    @Override
    @Transactional
    public void saveAll(Collection<Bar> bars) {
        if (bars.isEmpty()) {
            return;
        }
        Map<Symbol, Long> instrumentIds = ensureInstruments(bars);

        SqlParameterSource[] rows = bars.stream()
                .map(bar -> new MapSqlParameterSource()
                        .addValue("instrumentId", instrumentIds.get(bar.symbol()))
                        .addValue("timeframe", bar.timeframe().name())
                        .addValue("feed", bar.feed().name())
                        .addValue("ts", toUtc(bar.openTime()))
                        .addValue("open", bar.open())
                        .addValue("high", bar.high())
                        .addValue("low", bar.low())
                        .addValue("close", bar.close())
                        .addValue("volume", bar.volume()))
                .toArray(SqlParameterSource[]::new);

        // A JDBC batch sends many parameter sets for one prepared statement in a single round
        // trip, instead of one network round trip per bar.
        batchJdbc.batchUpdate(UPSERT_BAR, rows);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Bar> find(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant from, Instant to) {
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to: [" + from + ", " + to + ")");
        }
        return jdbc.sql(FIND_RANGE)
                .param("symbol", symbol.value())
                .param("timeframe", timeframe.name())
                .param("feed", feed.name())
                .param("from", toUtc(from))
                .param("to", toUtc(to))
                .query(JdbcBarRepository::mapBar)
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Instant> latestOpenTime(Symbol symbol, Timeframe timeframe, DataFeed feed) {
        return jdbc.sql(LATEST)
                .param("symbol", symbol.value())
                .param("timeframe", timeframe.name())
                .param("feed", feed.name())
                .query(OffsetDateTime.class)
                .optional() // empty when the series has no bars yet
                .map(OffsetDateTime::toInstant);
    }

    /** Creates any missing instruments, then returns the id of every symbol in the batch. */
    private Map<Symbol, Long> ensureInstruments(Collection<Bar> bars) {
        List<String> symbols = bars.stream().map(b -> b.symbol().value()).distinct().toList();

        batchJdbc.batchUpdate(UPSERT_INSTRUMENT, symbols.stream()
                .map(s -> new MapSqlParameterSource("symbol", s))
                .toArray(SqlParameterSource[]::new));

        return jdbc.sql("SELECT id, symbol FROM instrument WHERE symbol IN (:symbols)")
                .param("symbols", symbols)
                .query((rs, n) -> Map.entry(new Symbol(rs.getString("symbol")), rs.getLong("id")))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static Bar mapBar(ResultSet rs, int rowNum) throws SQLException {
        return new Bar(
                new Symbol(rs.getString("symbol")),
                Timeframe.valueOf(rs.getString("timeframe")),
                DataFeed.valueOf(rs.getString("feed")),
                rs.getObject("ts", OffsetDateTime.class).toInstant(),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                rs.getLong("volume"));
    }

    /**
     * JDBC 4.2 maps {@code timestamptz} to {@link OffsetDateTime}; the PostgreSQL driver doesn't
     * accept {@link Instant} directly. Converting at this boundary, always to UTC, keeps the
     * domain on Instant and the JVM's default time zone out of the picture.
     */
    private static OffsetDateTime toUtc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
