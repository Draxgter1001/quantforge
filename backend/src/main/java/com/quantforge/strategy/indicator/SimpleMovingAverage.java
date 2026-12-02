package com.quantforge.strategy.indicator;

/**
 * Simple moving average: the arithmetic mean of the last {@code period} inputs.
 *
 * <p><b>Data structure:</b> a fixed-size <i>ring buffer</i> plus a running sum. Each update
 * subtracts the value leaving the window and adds the one entering it, so an update is O(1)
 * regardless of the period. Re-summing the window on every bar would be O(period).
 *
 * <p><b>Floating-point drift:</b> a running sum that is endlessly added to and subtracted from
 * accumulates rounding error, which grows over millions of updates. Once per full cycle of the
 * buffer we recompute the sum exactly from the window. That costs O(period) every
 * {@code period} updates: still O(1) amortised, and the error can never build up.
 *
 * <p>Not thread-safe: one instance belongs to one strategy instance, fed by one thread.
 */
public final class SimpleMovingAverage implements Indicator {

    private final int period;
    private final double[] window;
    private int count;   // inputs seen so far, capped at period
    private int next;    // ring buffer slot the next input goes into
    private double sum;

    public SimpleMovingAverage(int period) {
        if (period < 1) {
            throw new IllegalArgumentException("period must be at least 1, got " + period);
        }
        this.period = period;
        this.window = new double[period];
    }

    @Override
    public void update(double input) {
        if (!Double.isFinite(input)) {
            throw new IllegalArgumentException("input must be a finite number, got " + input);
        }
        if (count < period) {
            count++;
            sum += input;
        } else {
            sum += input - window[next]; // the oldest value leaves, the new one enters
        }
        window[next] = input;
        next = (next + 1) % period;

        if (next == 0) {
            resynchroniseSum(); // once per full turn of the ring buffer
        }
    }

    @Override
    public boolean isReady() {
        return count == period;
    }

    @Override
    public double value() {
        if (!isReady()) {
            throw new IllegalStateException("SMA(%d) needs %d more inputs".formatted(period, period - count));
        }
        return sum / period;
    }

    public int period() {
        return period;
    }

    private void resynchroniseSum() {
        double exact = 0;
        for (int i = 0; i < count; i++) {
            exact += window[i];
        }
        sum = exact;
    }

    @Override
    public String toString() {
        return "SMA(" + period + ")";
    }
}