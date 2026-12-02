package com.quantforge.backtest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import org.junit.jupiter.api.Test;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.TestBars;
import com.quantforge.strategy.Signal;
import com.quantforge.strategy.SmaCrossover;
import com.quantforge.strategy.Strategy;
import com.quantforge.strategy.StrategyDefinition;

/**
 * Engine tests drive a <b>scripted strategy</b> that emits predetermined signals. That isolates
 * the engine (execution timing, prices, fees, accounting) from any real strategy logic, and
 * keeps every number checkable by hand. The worked arithmetic is in the comments.
 */
class BacktestEngineTest {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");
    private static final Signal ENTER = new Signal.EnterLong("test entry");
    private static final Signal EXIT = new Signal.ExitLong("test exit");
    private static final Signal HOLD = Signal.HOLD;

    /** $1,000 cash, 100 bp (1%) slippage, 10 bp fee, $1 commission: large numbers that are easy to follow. */
    private static final BacktestConfig CONFIG = new BacktestConfig(new BigDecimal("1000.00"),
            new BigDecimal("100"), new BigDecimal("10"), new BigDecimal("1.00"), BigDecimal.ONE);

    //              open   high   low    close
    // bar 0        100    106    99     105    signal: ENTER
    // bar 1        100    111    99     110    buy fills here, at the OPEN (100), not bar 0's close (105)
    // bar 2        110    121    109    120    signal: EXIT
    // bar 3        120    121    114    115    sell fills here, at the open (120)
    private static final List<Bar> BARS = List.of(
            bar(0, "100", "106", "99", "105"),
            bar(1, "100", "111", "99", "110"),
            bar(2, "110", "121", "109", "120"),
            bar(3, "120", "121", "114", "115"));

    private final BacktestEngine engine = new BacktestEngine();

    @Test
    void entersAtTheNextBarsOpenNeverAtTheSignalBarsClose() {
        BacktestResult result = engine.run(scripted(ENTER, HOLD, EXIT, HOLD), BARS, CONFIG);

        Fill buy = result.fills().getFirst();
        assertThat(buy.time()).isEqualTo(T0.plusSeconds(60)); // bar 1's open time
        // Fill price = bar 1 open 100 × (1 + 1% slippage) = 101.0000.
        // With look-ahead (filling at bar 0's close of 105) it would have been 106.05.
        assertThat(buy.price()).isEqualByComparingTo("101.0000");
    }

    @Test
    void sizesTheOrderAndChargesFeesExactly() {
        BacktestResult result = engine.run(scripted(ENTER, HOLD, EXIT, HOLD), BARS, CONFIG);

        // Budget = 1000 - 1 commission = 999. Cost per share = 101 × (1 + 0.1%) = 101.101.
        // 999 / 101.101 = 9.88, so 9 whole shares. Notional = 909.00.
        // Fee = 1.00 + 909.00 × 0.001 = 1.909, rounded UP to 1.91.
        Fill buy = result.fills().getFirst();
        assertThat(buy.quantity()).isEqualTo(9);
        assertThat(buy.notional()).isEqualByComparingTo("909.00");
        assertThat(buy.fee()).isEqualByComparingTo("1.91");

        // Sell at bar 3 open 120 × (1 - 1%) = 118.8000. Notional = 1069.20.
        // Fee = 1.00 + 1.0692 = 2.0692, rounded UP to 2.07.
        Fill sell = result.fills().get(1);
        assertThat(sell.price()).isEqualByComparingTo("118.8000");
        assertThat(sell.fee()).isEqualByComparingTo("2.07");

        // P&L = 1069.20 - 909.00 - (1.91 + 2.07) = 156.22.
        assertThat(result.trades()).singleElement()
                .satisfies(t -> assertThat(t.netPnl()).isEqualByComparingTo("156.22"));
    }

    @Test
    void marksTheEquityCurveToMarketAtEveryClose() {
        BacktestResult result = engine.run(scripted(ENTER, HOLD, EXIT, HOLD), BARS, CONFIG);

        // bar 0: flat                                   = 1000.00
        // bar 1: cash 1000 - 909.00 - 1.91 = 89.09; + 9 × 110 close = 1079.09
        // bar 2: 89.09 + 9 × 120                         = 1169.09
        // bar 3: sold: 89.09 + 1069.20 - 2.07            = 1156.22
        assertThat(result.equityCurve()).extracting(EquityPoint::equity)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1000.00"), new BigDecimal("1079.09"),
                        new BigDecimal("1169.09"), new BigDecimal("1156.22"));
        assertThat(result.metrics().totalFees()).isEqualByComparingTo("3.98");
        assertThat(result.metrics().exposure()).isEqualTo(0.5); // long at the close of bars 1 and 2
    }

    @Test
    void ignoresEntriesWhileLongAndExitsWhileFlat() {
        // ENTER (ok), ENTER (already long: ignored), EXIT (ok), EXIT (flat by then: ignored)
        BacktestResult result = engine.run(scripted(ENTER, ENTER, EXIT, EXIT), BARS, CONFIG);

        assertThat(result.ignoredSignals()).isEqualTo(2);
        assertThat(result.fills()).hasSize(2);
    }

    @Test
    void aSignalOnTheLastBarIsNeverFilled() {
        BacktestResult result = engine.run(scripted(HOLD, HOLD, HOLD, ENTER), BARS, CONFIG);

        assertThat(result.fills()).isEmpty(); // there is no next open to fill at
    }

    @Test
    void rejectsAnEntryThatCantAffordOneShare() {
        var tinyAccount = new BacktestConfig(new BigDecimal("50.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ONE);

        BacktestResult result = engine.run(scripted(ENTER), BARS, tinyAccount);

        assertThat(result.rejectedOrders()).isEqualTo(1);
        assertThat(result.fills()).isEmpty();
    }

    @Test
    void refusesToRunWithoutEnoughBarsToWarmUp() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> engine.run(new SmaCrossover(2, 4), BARS, CONFIG))
                .withMessageContaining("needs more than 4 bars");
    }

    // ----- helpers -----

    private static Bar bar(int minute, String open, String high, String low, String close) {
        return TestBars.bar(TestBars.AAPL, T0.plusSeconds(60L * minute), open, high, low, close, 1_000);
    }

    /** A stub strategy: emits the given signals in order, then HOLD forever. */
    private static StrategyDefinition scripted(Signal... signals) {
        return new StrategyDefinition() {
            @Override
            public String name() {
                return "scripted";
            }

            @Override
            public Strategy newInstance() {
                Iterator<Signal> script = List.of(signals).iterator();
                return new Strategy() {
                    @Override
                    public Signal onBar(Bar bar) {
                        return script.hasNext() ? script.next() : Signal.HOLD;
                    }

                    @Override
                    public int warmUpBars() {
                        return 0;
                    }
                };
            }
        };
    }
}