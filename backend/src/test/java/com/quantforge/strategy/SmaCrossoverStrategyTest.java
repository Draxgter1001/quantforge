package com.quantforge.strategy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.TestBars;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Strategy tests use tiny periods (2 over 3) and hand-picked prices, so every expected signal
 * can be checked with pencil and paper. The worked numbers are in the comments.
 */
class SmaCrossoverStrategyTest {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");
    private static final SmaCrossover FAST_2_SLOW_3 = new SmaCrossover(2, 3);

    @Test
    void entersOnCrossAboveAndExitsOnCrossBelow() {
        //  i : 0   1   2   3   4     5   6   7     8   9
        // px : 10  9   8   7   8     9   10  9     8   7
        // f2 : -  9.5 8.5 7.5 7.5   8.5 9.5 9.5   8.5 7.5
        // s3 : -   -   9   8  7.67   8   9  9.33   9   8
        // side:        -   -   -     +   +   +     -   -
        List<Signal> signals = run(FAST_2_SLOW_3, 10, 9, 8, 7, 8, 9, 10, 9, 8, 7);

        assertThat(signals.get(5)).isInstanceOf(Signal.EnterLong.class);
        assertThat(signals.get(8)).isInstanceOf(Signal.ExitLong.class);
        assertThat(indicesOfActions(signals)).containsExactly(5, 8); // nothing else fired
    }

    @Test
    void neverSignalsDuringWarmUpOrOnTheFirstReadyBar() {
        // Fast is already above slow on the first ready bar (i=2): that's a state, not a crossing.
        List<Signal> signals = run(FAST_2_SLOW_3, 1, 2, 3, 4, 5);

        assertThat(indicesOfActions(signals)).isEmpty();
    }

    @Test
    void touchingWithoutCrossingIsNotASignal() {
        //  i : 0  1  2    3    4
        // px : 1  2  3    1    6
        // f2 : - 1.5 2.5  2   3.5
        // s3 : -  -  2    2   3.33
        // spread:   +   0 (touch)  +   -> still the same side: no new entry
        List<Signal> signals = run(FAST_2_SLOW_3, 1, 2, 3, 1, 6);

        assertThat(indicesOfActions(signals)).isEmpty();
    }

    @Test
    void aFlatMarketProducesNoSignals() {
        List<Signal> signals = run(FAST_2_SLOW_3, 100, 100, 100, 100, 100, 100);

        assertThat(indicesOfActions(signals)).isEmpty();
    }

    @Test
    void isDeterministicAndInstancesAreIndependent() {
        double[] prices = {10, 9, 8, 7, 8, 9, 10, 9, 8, 7};

        List<Signal> first = run(FAST_2_SLOW_3, prices);
        List<Signal> second = run(FAST_2_SLOW_3, prices); // a fresh instance from the same definition

        assertThat(second).isEqualTo(first);
    }

    @Test
    void rejectsBarsOutOfTimeOrder() {
        Strategy strategy = FAST_2_SLOW_3.newInstance();
        strategy.onBar(TestBars.bar(T0.plusSeconds(60), "10"));

        assertThatIllegalStateException()
                .isThrownBy(() -> strategy.onBar(TestBars.bar(T0, "10")))
                .withMessageContaining("time order");
    }

    @Test
    void rejectsBarsFromAnotherSeries() {
        Strategy strategy = FAST_2_SLOW_3.newInstance();
        strategy.onBar(TestBars.bar(T0, "10"));
        Bar msft = TestBars.bar(new Symbol("MSFT"), T0.plusSeconds(60), "10", "10", "10", "10", 1);

        assertThatIllegalStateException().isThrownBy(() -> strategy.onBar(msft));
    }

    @Test
    void definitionValidatesItsParameters() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SmaCrossover(0, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> new SmaCrossover(5, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> new SmaCrossover(5, 2_000));
        assertThat(new SmaCrossover(10, 30).name()).isEqualTo("SMA crossover 10/30");
        assertThat(new SmaCrossover(10, 30).newInstance().warmUpBars()).isEqualTo(30);
    }

    // ----- helpers -----

    /** Feeds one-minute bars with the given closes to a fresh instance; returns one signal per bar. */
    private static List<Signal> run(StrategyDefinition definition, double... closes) {
        Strategy strategy = definition.newInstance();
        List<Signal> signals = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            signals.add(strategy.onBar(TestBars.bar(T0.plusSeconds(60L * i), String.valueOf(closes[i]))));
        }
        return signals;
    }

    private static List<Integer> indicesOfActions(List<Signal> signals) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < signals.size(); i++) {
            if (!(signals.get(i) instanceof Signal.Hold)) {
                indices.add(i);
            }
        }
        return indices;
    }
}