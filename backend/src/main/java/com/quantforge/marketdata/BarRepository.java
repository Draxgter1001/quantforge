package com.quantforge.marketdata;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for bars: what the rest of the system may do with stored market data.
 *
 * <p>Callers (the backfill job, the backtester's historical feed) depend on this interface,
 * not on SQL. This is the <b>Dependency Inversion Principle</b>: high-level policy (backtesting)
 * doesn't depend on low-level detail (JDBC); both depend on this abstraction. In unit tests the
 * backtester can then use a simple in-memory implementation.
 */
public interface BarRepository {

    /**
     * Inserts the bars, or updates any that already exist with different values.
     *
     * <p><b>Idempotent:</b> saving the same bars twice leaves the database unchanged. Ingestion
     * jobs can therefore be retried safely after a crash or a timeout, which matters because
     * network calls to a data provider <i>will</i> fail sometimes.
     */
    void saveAll(Collection<Bar> bars);

    /**
     * Bars for one series in the half-open interval {@code [from, to)}, oldest first.
     *
     * <p>Half-open ranges compose without overlap: [Jan, Feb) + [Feb, Mar) = [Jan, Mar), and a
     * bar exactly at a boundary is never returned twice.
     */
    List<Bar> find(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant from, Instant to);

    /** Open time of the newest stored bar, so a backfill can resume from where it stopped. */
    Optional<Instant> latestOpenTime(Symbol symbol, Timeframe timeframe, DataFeed feed);
}
