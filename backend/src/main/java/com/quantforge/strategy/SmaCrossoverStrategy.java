package com.quantforge.strategy;

import com.quantforge.marketdata.Bar;
import com.quantforge.strategy.indicator.SimpleMovingAverage;
import java.time.Instant;

/**
 * Running instance of {@link SmaCrossover}. Package-private: callers only ever see the
 * {@link Strategy} interface, obtained through the definition.
 *
 * <p><b>Crossover = a change of side, not a position.</b> "Fast above slow" is a <i>state</i>;
 * a crossover is the <i>event</i> of that state changing. So we remember which side the fast
 * average was on and emit a signal only when it flips. Two consequences:
 * <ul>
 *   <li>The first bar after warm-up never signals, even if fast is already above slow. We
 *       haven't seen a crossing, only arrived in the middle of a trend.</li>
 *   <li>Touching without crossing (above, exactly equal, above again) is not a crossover. The
 *       side only updates on a non-zero spread, so an equal bar changes nothing. A naive
 *       "previous &lt;= 0 and current &gt; 0" check would fire a second entry here.</li>
 * </ul>
 */
final class SmaCrossoverStrategy implements Strategy {

    private final SmaCrossover definition;
    private final SimpleMovingAverage fast;
    private final SimpleMovingAverage slow;

    /** +1 = fast was above slow, -1 = below, 0 = unknown (still warming up, or always equal). */
    private int side = 0;
    private Bar previousBar;

    SmaCrossoverStrategy(SmaCrossover definition) {
        this.definition = definition;
        this.fast = new SimpleMovingAverage(definition.fastPeriod());
        this.slow = new SimpleMovingAverage(definition.slowPeriod());
    }

    @Override
    public Signal onBar(Bar bar) {
        requireNextInSeries(bar);

        double close = bar.close().doubleValue();
        fast.update(close);
        slow.update(close);
        if (!slow.isReady()) { // the fast average is always ready first: its period is shorter
            return Signal.HOLD;
        }

        double spread = fast.value() - slow.value();
        int newSide = (int) Math.signum(spread);
        if (newSide == 0) {
            return Signal.HOLD; // touching is not crossing: keep the last known side
        }

        int oldSide = side;
        side = newSide;
        if (oldSide == -1 && newSide == 1) {
            return new Signal.EnterLong("%s crossed above %s".formatted(fast, slow));
        }
        if (oldSide == 1 && newSide == -1) {
            return new Signal.ExitLong("%s crossed below %s".formatted(fast, slow));
        }
        return Signal.HOLD;
    }

    @Override
    public int warmUpBars() {
        return definition.slowPeriod();
    }

    /**
     * Fail fast on misuse. Bars out of order, or from a different series, mean a bug in the
     * caller (the engine), and silently continuing would produce plausible but wrong signals.
     */
    private void requireNextInSeries(Bar bar) {
        if (previousBar != null) {
            Instant previous = previousBar.openTime();
            if (!bar.openTime().isAfter(previous)) {
                throw new IllegalStateException("bars must arrive in time order: %s after %s"
                        .formatted(bar.openTime(), previous));
            }
            if (!bar.symbol().equals(previousBar.symbol()) || bar.timeframe() != previousBar.timeframe()) {
                throw new IllegalStateException("a strategy instance tracks one series: got %s %s after %s %s"
                        .formatted(bar.symbol(), bar.timeframe(), previousBar.symbol(), previousBar.timeframe()));
            }
        }
        previousBar = bar;
    }
}