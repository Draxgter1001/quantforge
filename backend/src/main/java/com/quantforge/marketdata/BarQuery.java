package com.quantforge.marketdata;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Identifies one series and a half-open time range {@code [from, to)} within it.
 *
 * <p>Grouping the five values that always travel together into one type is a <i>parameter
 * object</i>: it removes long argument lists, and the range rule is checked once, here.
 */
public record BarQuery(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant from, Instant to) {

    public BarQuery {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(timeframe, "timeframe");
        Objects.requireNonNull(feed, "feed");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to: [" + from + ", " + to + ")");
        }
    }

    public Duration duration() {
        return Duration.between(from, to);
    }

    /** Same series, different range. Records are immutable, so "changing" means copying. */
    public BarQuery withRange(Instant newFrom, Instant newTo) {
        return new BarQuery(symbol, timeframe, feed, newFrom, newTo);
    }
}