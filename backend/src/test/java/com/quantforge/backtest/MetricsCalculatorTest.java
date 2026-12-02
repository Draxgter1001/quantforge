package com.quantforge.backtest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import org.junit.jupiter.api.Test;

/**
 * Each metric is a pure function, tested on small inputs whose answer is known independently
 * (by hand, or from Python's statistics module for the Sharpe ratio).
 */
class MetricsCalculatorTest {

    @Test
    void maxDrawdownIsTheWorstFallFromARunningPeak() {
        // Peak 120 -> trough 90 is -25%. Later 130 -> 117 is only -10%.
        assertThat(MetricsCalculator.maxDrawdown(List.of(100.0, 120.0, 90.0, 130.0, 117.0)))
                .isCloseTo(0.25, within(1e-12));
    }

    @Test
    void aCurveThatOnlyRisesHasNoDrawdown() {
        assertThat(MetricsCalculator.maxDrawdown(List.of(100.0, 101.0, 105.0, 110.0))).isZero();
    }

    @Test
    void sharpeIsMeanOverSampleStdDevAnnualised() {
        // Reference: statistics.mean(r) / statistics.stdev(r) * sqrt(252) in Python = 6.148170459575759
        assertThat(MetricsCalculator.sharpe(List.of(0.01, -0.01, 0.02, 0.0)))
                .isCloseTo(6.148170459575759, within(1e-12));
    }

    @Test
    void sharpeIsUndefinedWithoutEnoughDataOrVolatility() {
        assertThat(MetricsCalculator.sharpe(List.of(0.01))).isNull();
        assertThat(MetricsCalculator.sharpe(List.of(0.01, 0.01, 0.01))).isNull();
    }

    @Test
    void cagrAnnualisesCompoundGrowth() {
        // 100 -> 121 over exactly two years: sqrt(1.21) - 1 = 10% a year.
        Duration twoYears = Duration.ofSeconds((long) (2 * 365.25 * 24 * 3600));
        assertThat(MetricsCalculator.cagr(new BigDecimal("100"), new BigDecimal("121"), twoYears))
                .isCloseTo(0.10, within(1e-12));
    }

    @Test
    void cagrIsNotReportedForVeryShortPeriods() {
        assertThat(MetricsCalculator.cagr(new BigDecimal("100"), new BigDecimal("102"), Duration.ofDays(7)))
                .isNull();
    }

    @Test
    void winRateAndProfitFactorComeFromClosedTrades() {
        List<Trade> trades = List.of(trade("30"), trade("-10"), trade("20"), trade("-20"));

        assertThat(MetricsCalculator.winRate(trades)).isEqualTo(0.5);
        assertThat(MetricsCalculator.profitFactor(trades)).isCloseTo(50.0 / 30.0, within(1e-12));
    }

    @Test
    void profitFactorIsUndefinedWithoutLosingTrades() {
        assertThat(MetricsCalculator.profitFactor(List.of(trade("5"), trade("7")))).isNull();
        assertThat(MetricsCalculator.winRate(List.of())).isNull();
    }

    @Test
    void dailyReturnsUseTheLastEquityOfEachExchangeDay() {
        // Two intraday points on 2 Nov (New York time) and one on 3 Nov. Only the last of each day counts.
        List<EquityPoint> curve = List.of(
                point("2026-11-02T15:00:00Z", "1010"),
                point("2026-11-02T20:00:00Z", "1050"),   // 15:00 in New York, same trading day
                point("2026-11-03T20:00:00Z", "1029"));

        assertThat(MetricsCalculator.dailyReturns(new BigDecimal("1000"), curve))
                .containsExactly(0.050000000000000044, -0.020000000000000018); // 1050/1000 - 1, 1029/1050 - 1
    }

    // ----- helpers -----

    private static Trade trade(String netPnl) {
        BigDecimal notional = new BigDecimal("100");
        Instant t = Instant.parse("2026-11-02T14:30:00Z");
        return new Trade(t, notional, t.plusSeconds(60), notional, 1, notional, notional, BigDecimal.ZERO,
                new BigDecimal(netPnl));
    }

    private static EquityPoint point(String time, String equity) {
        return new EquityPoint(Instant.parse(time), new BigDecimal(equity));
    }
}