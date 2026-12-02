package com.quantforge.backtest;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;

/**
 * A round trip: one entry fill and the matching exit fill.
 *
 * @param fees   entry fee + exit fee
 * @param netPnl exit notional - entry notional - fees: what the trade actually earned
 */
public record Trade(
        Instant entryTime,
        BigDecimal entryPrice,
        Instant exitTime,
        BigDecimal exitPrice,
        long quantity,
        BigDecimal entryNotional,
        BigDecimal exitNotional,
        BigDecimal fees,
        BigDecimal netPnl) {

    public boolean isWinner() {
        return netPnl.signum() > 0;
    }

    /**
     * Net return on the capital committed. A statistic, so a {@code double} is fine here.
     * {@code MathContext.DECIMAL64} gives a 16-digit quotient without risking the
     * "non-terminating decimal expansion" exception of an unbounded BigDecimal division.
     */
    public double returnFraction() {
        return netPnl.divide(entryNotional, MathContext.DECIMAL64).doubleValue();
    }

    public Duration holdingPeriod() {
        return Duration.between(entryTime, exitTime);
    }
}