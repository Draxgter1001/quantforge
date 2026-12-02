package com.quantforge.strategy;

/**
 * Definition of the classic moving-average crossover strategy.
 *
 * <p>Two simple moving averages of the close: a fast one (short period, reacts quickly) and a
 * slow one (long period, smooth). When the fast average crosses <i>above</i> the slow one,
 * recent prices are rising relative to the longer trend: enter long. When it crosses
 * <i>below</i>: exit. It's a trend-following strategy: it does well in sustained trends and
 * gets whipsawed (many small losses) in sideways markets, which backtests will show.
 *
 * @param fastPeriod bars in the fast average, at least 1
 * @param slowPeriod bars in the slow average, greater than fastPeriod
 */
public record SmaCrossover(int fastPeriod, int slowPeriod) implements StrategyDefinition {

    /** Upper bound to keep memory per instance predictable (one double per bar of period). */
    static final int MAX_PERIOD = 1_000;

    public SmaCrossover {
        if (fastPeriod < 1) {
            throw new IllegalArgumentException("fastPeriod must be at least 1, got " + fastPeriod);
        }
        if (slowPeriod <= fastPeriod) {
            throw new IllegalArgumentException(
                    "slowPeriod (%d) must be greater than fastPeriod (%d)".formatted(slowPeriod, fastPeriod));
        }
        if (slowPeriod > MAX_PERIOD) {
            throw new IllegalArgumentException("slowPeriod must be at most " + MAX_PERIOD + ", got " + slowPeriod);
        }
    }

    @Override
    public String name() {
        return "SMA crossover %d/%d".formatted(fastPeriod, slowPeriod);
    }

    @Override
    public Strategy newInstance() {
        return new SmaCrossoverStrategy(this);
    }
}