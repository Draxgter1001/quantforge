package com.quantforge.strategy.indicator;

/**
 * A <b>streaming</b> technical indicator: it receives one input at a time and keeps whatever
 * state it needs to produce the current value.
 *
 * <p>Why streaming rather than "compute over a whole price array"? Live trading receives bars
 * one by one. If backtests use the same incremental code, the indicator physically cannot see
 * future bars, and a whole class of look-ahead bugs is ruled out by design rather than by care.
 *
 * <p>Indicators work in {@code double}: they are statistics over thousands of values, where
 * speed matters and a relative error of 1e-15 is irrelevant. Money (cash, fills, P&amp;L) stays
 * {@code BigDecimal}.
 */
public interface Indicator {

    /** Feeds the next input value (typically a bar's close). */
    void update(double input);

    /** True once enough inputs have arrived for {@link #value()} to be meaningful. */
    boolean isReady();

    /**
     * The current value.
     *
     * @throws IllegalStateException if not {@link #isReady() ready} yet; returning 0 or NaN
     *         instead would let a warm-up bug pass silently into trading decisions
     */
    double value();
}