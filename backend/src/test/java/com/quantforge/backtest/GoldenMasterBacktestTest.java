package com.quantforge.backtest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.Timeframe;
import com.quantforge.strategy.SmaCrossover;

/**
 * <b>Golden-master (characterisation) test.</b> A fixed dataset goes in; the complete result
 * is compared with values recorded when the engine was first verified.
 *
 * <p>Unit tests check individual rules. This test checks that the <i>combination</i> of every
 * rule (fill timing, slippage, fees, rounding, sizing, metrics) still produces exactly the same
 * numbers. Any change to the engine that moves a number here fails the build. If the change is
 * intended (say, a better fill model), update the expected values in the same commit and explain
 * why in the commit message. The diff then documents the behaviour change.
 *
 * <p>The data is synthetic (a seeded random walk), not real prices, so it can live in the repo.
 * It happens to make a useful point: on this series the SMA crossover <b>loses 9.5%</b> while
 * buy-and-hold gains about 40%. Trend-following gets whipsawed in choppy markets, and only an
 * honest backtest with costs shows that.
 */
class GoldenMasterBacktestTest {

    private static final String DATASET = "/backtest/synthetic-daily-504.csv";
    private static BacktestResult result;

    @BeforeAll
    static void runOnce() throws IOException {
        List<Bar> bars = loadBars();
        assertThat(bars).hasSize(504);
        result = new BacktestEngine().run(new SmaCrossover(10, 30), bars, BacktestConfig.defaults());
    }

    @Test
    void moneyFiguresAreExact() {
        PerformanceMetrics m = result.metrics();
        assertThat(m.finalEquity()).isEqualByComparingTo("9053.30");
        assertThat(m.totalFees()).isEqualByComparingTo("21.68");
    }

    @Test
    void tradingActivityIsUnchanged() {
        assertThat(result.metrics().tradeCount()).isEqualTo(11);
        assertThat(result.fills()).hasSize(22);
        // The first crossover after warm-up is downward: an exit while flat, ignored.
        assertThat(result.ignoredSignals()).isEqualTo(1);
        assertThat(result.rejectedOrders()).isZero();

        Trade first = result.trades().getFirst();
        assertThat(first.entryTime()).isEqualTo(Instant.parse("2024-05-08T05:00:00Z"));
        assertThat(first.entryPrice()).isEqualByComparingTo("135.5578");
        assertThat(first.quantity()).isEqualTo(73);
        assertThat(first.netPnl()).isEqualByComparingTo("247.84");
    }

    @Test
    void ratiosAreUnchanged() {
        // Doubles get a tolerance: Math.pow and Math.sqrt may differ in the last bit between
        // CPUs and JDK builds. BigDecimal figures above are exact everywhere.
        PerformanceMetrics m = result.metrics();
        assertThat(m.totalReturn()).isCloseTo(-0.09467, within(1e-12));
        assertThat(m.cagr()).isCloseTo(-0.050291078318761, within(1e-9));
        assertThat(m.maxDrawdown()).isCloseTo(0.226567847035103, within(1e-9));
        assertThat(m.sharpe()).isCloseTo(-0.325357322715244, within(1e-9));
        assertThat(m.winRate()).isCloseTo(4.0 / 11.0, within(1e-12));
        assertThat(m.profitFactor()).isCloseTo(0.5136798413693198, within(1e-9));
        assertThat(m.exposure()).isCloseTo(210.0 / 504.0, within(1e-12));
    }

    private static List<Bar> loadBars() throws IOException {
        var symbol = new Symbol("SYNTH");
        List<Bar> bars = new ArrayList<>();
        try (var in = Objects.requireNonNull(GoldenMasterBacktestTest.class.getResourceAsStream(DATASET), DATASET);
             var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#") || line.startsWith("time")) {
                    continue; // comments and header
                }
                String[] f = line.split(",");
                bars.add(new Bar(symbol, Timeframe.D1, DataFeed.IEX, Instant.parse(f[0]),
                        new BigDecimal(f[1]), new BigDecimal(f[2]), new BigDecimal(f[3]), new BigDecimal(f[4]),
                        Long.parseLong(f[5])));
            }
        }
        return bars;
    }
}