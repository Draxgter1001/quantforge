package com.quantforge.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One OHLCV bar: open, high, low and close prices and traded volume over one {@link Timeframe},
 * starting at {@code openTime}.
 *
 * <p>Design notes:
 * <ul>
 *   <li><b>Immutable record:</b> bars are historical facts, never edited in place. Immutable
 *       objects are safe to share between threads (the live feed and the strategy) without
 *       locks.</li>
 *   <li><b>Valid by construction:</b> the compact constructor enforces the OHLC invariants, so a
 *       strategy can never receive a bar where low > high. The database enforces the same rule
 *       ({@code price_bar_ohlc_consistent}): defence in depth.</li>
 *   <li><b>{@link BigDecimal}, compared with {@code compareTo}:</b> {@code equals} treats 1.0 and
 *       1.00 as different (it compares scale too), while {@code compareTo} compares numeric value.</li>
 *   <li><b>{@link Instant}:</b> an absolute point on the UTC timeline, so there is no time zone or
 *       DST ambiguity.</li>
 * </ul>
 */
public record Bar(
        Symbol symbol,
        Timeframe timeframe,
        DataFeed feed,
        Instant openTime,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume) {

    public Bar {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(timeframe, "timeframe");
        Objects.requireNonNull(feed, "feed");
        Objects.requireNonNull(openTime, "openTime");
        requirePositive(open, "open");
        requirePositive(high, "high");
        requirePositive(low, "low");
        requirePositive(close, "close");
        if (high.compareTo(open.max(close)) < 0) {
            throw new IllegalArgumentException(
                    "high %s is below open/close in bar %s %s".formatted(high, symbol, openTime));
        }
        if (low.compareTo(open.min(close)) > 0) {
            throw new IllegalArgumentException(
                    "low %s is above open/close in bar %s %s".formatted(low, symbol, openTime));
        }
        if (volume < 0) {
            throw new IllegalArgumentException("volume must not be negative: " + volume);
        }
    }

    /**
     * End of the bar's period (exclusive). Bars cover half-open intervals [openTime, closeTime),
     * so consecutive bars meet exactly, with no overlap and no gap.
     */
    public Instant closeTime() {
        return openTime.plus(timeframe.duration());
    }

    private static void requirePositive(BigDecimal value, String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }
}
