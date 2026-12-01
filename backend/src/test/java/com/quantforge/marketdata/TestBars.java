package com.quantforge.marketdata;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Test data builder. Tests state only what matters to them ("a bar at 09:30 closing at 101")
 * and get valid defaults for everything else, so they stay short and don't break when Bar
 * gains a field: only this class changes.
 */
public final class TestBars {

    public static final Symbol AAPL = new Symbol("AAPL");

    private TestBars() {
    }

    /** A valid one-minute IEX bar for AAPL with open = close = {@code price}. */
    public static Bar bar(Instant openTime, String price) {
        return bar(AAPL, openTime, price, price, price, price, 1_000);
    }

    public static Bar bar(Symbol symbol, Instant openTime,
                          String open, String high, String low, String close, long volume) {
        return new Bar(symbol, Timeframe.M1, DataFeed.IEX, openTime,
                new BigDecimal(open), new BigDecimal(high), new BigDecimal(low), new BigDecimal(close),
                volume);
    }
}
