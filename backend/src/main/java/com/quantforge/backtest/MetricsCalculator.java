package com.quantforge.backtest;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure functions from a finished backtest to its {@link PerformanceMetrics}.
 *
 * <p>Each metric is a small static method with no side effects, so each can be tested on
 * hand-made inputs whose answer is known in advance.
 */
final class MetricsCalculator {

    /** US equities trade about 252 days a year; the standard factor for annualising daily stats. */
    static final double TRADING_DAYS_PER_YEAR = 252.0;
    static final ZoneId EXCHANGE_ZONE = ZoneId.of("America/New_York");
    private static final Duration MIN_PERIOD_FOR_CAGR = Duration.ofDays(30);
    private static final double SECONDS_PER_YEAR = 365.25 * 24 * 3600;

    private MetricsCalculator() {
    }

    static PerformanceMetrics compute(BigDecimal initialEquity, Instant start, List<EquityPoint> curve,
                                      List<Trade> trades, List<Fill> fills, int barsInMarket) {
        BigDecimal finalEquity = curve.isEmpty() ? initialEquity : curve.getLast().equity();
        Instant end = curve.isEmpty() ? start : curve.getLast().time();

        List<Double> equities = new ArrayList<>(curve.size() + 1);
        equities.add(initialEquity.doubleValue());
        curve.forEach(p -> equities.add(p.equity().doubleValue()));

        BigDecimal totalFees = fills.stream().map(Fill::fee).reduce(BigDecimal.ZERO, BigDecimal::add);

        return new PerformanceMetrics(
                initialEquity,
                finalEquity,
                totalReturn(initialEquity, finalEquity),
                cagr(initialEquity, finalEquity, Duration.between(start, end)),
                maxDrawdown(equities),
                sharpe(dailyReturns(initialEquity, curve)),
                trades.size(),
                winRate(trades),
                profitFactor(trades),
                totalFees,
                curve.isEmpty() ? 0.0 : (double) barsInMarket / curve.size());
    }

    static double totalReturn(BigDecimal initial, BigDecimal last) {
        return last.divide(initial, MathContext.DECIMAL64).doubleValue() - 1.0;
    }

    /** (final / initial)^(1 / years) - 1, or null when the period is too short to annualise. */
    static Double cagr(BigDecimal initial, BigDecimal last, Duration period) {
        if (period.compareTo(MIN_PERIOD_FOR_CAGR) < 0 || last.signum() <= 0) {
            return null;
        }
        double years = period.toSeconds() / SECONDS_PER_YEAR;
        double growth = last.divide(initial, MathContext.DECIMAL64).doubleValue();
        return Math.pow(growth, 1.0 / years) - 1.0;
    }

    /**
     * Largest fall from a running peak, as a fraction of that peak. One pass, O(n): track the
     * highest equity so far and the worst relative distance below it.
     */
    static double maxDrawdown(List<Double> equities) {
        double peak = Double.NEGATIVE_INFINITY;
        double worst = 0.0;
        for (double e : equities) {
            peak = Math.max(peak, e);
            if (peak > 0) {
                worst = Math.max(worst, (peak - e) / peak);
            }
        }
        return worst;
    }

    /**
     * Daily returns from the equity curve: the last equity of each exchange-local trading day,
     * compared with the previous day's (the first day is compared with the initial equity).
     *
     * <p>Why daily, whatever the bar size? Sharpe ratios are only comparable on the same
     * sampling frequency, and annualising minute returns needs a "minutes per year" that isn't
     * well defined (pre-market, half days). Daily is the industry convention.
     *
     * <p>A point's time is the bar's <i>close</i>; subtracting one nanosecond attributes it to the
     * day the bar belongs to (a daily bar closing at midnight belongs to the day before).
     */
    static List<Double> dailyReturns(BigDecimal initialEquity, List<EquityPoint> curve) {
        Map<LocalDate, Double> lastPerDay = new LinkedHashMap<>();
        for (EquityPoint p : curve) {
            LocalDate day = p.time().minusNanos(1).atZone(EXCHANGE_ZONE).toLocalDate();
            lastPerDay.put(day, p.equity().doubleValue()); // later points in a day overwrite earlier
        }
        List<Double> returns = new ArrayList<>(lastPerDay.size());
        double previous = initialEquity.doubleValue();
        for (double equity : lastPerDay.values()) {
            returns.add(equity / previous - 1.0);
            previous = equity;
        }
        return returns;
    }

    /**
     * Annualised Sharpe ratio, risk-free rate 0: mean / sample standard deviation × √252.
     * Sample (n - 1) deviation, because the returns are a sample of the strategy's behaviour,
     * not its whole population.
     */
    static Double sharpe(List<Double> returns) {
        int n = returns.size();
        if (n < 2) {
            return null;
        }
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        double sumSquares = 0;
        for (double r : returns) {
            sumSquares += (r - mean) * (r - mean);
        }
        double stdDev = Math.sqrt(sumSquares / (n - 1));
        if (stdDev == 0.0) {
            return null;
        }
        return mean / stdDev * Math.sqrt(TRADING_DAYS_PER_YEAR);
    }

    static Double winRate(List<Trade> trades) {
        if (trades.isEmpty()) {
            return null;
        }
        long winners = trades.stream().filter(Trade::isWinner).count();
        return (double) winners / trades.size();
    }

    /** Gross profit / gross loss. Above 1 means winners outweigh losers in money terms. */
    static Double profitFactor(List<Trade> trades) {
        BigDecimal grossProfit = BigDecimal.ZERO;
        BigDecimal grossLoss = BigDecimal.ZERO;
        for (Trade t : trades) {
            if (t.netPnl().signum() > 0) {
                grossProfit = grossProfit.add(t.netPnl());
            } else {
                grossLoss = grossLoss.add(t.netPnl().negate());
            }
        }
        if (grossLoss.signum() == 0) {
            return null; // no losses: the ratio is undefined (division by zero), not "infinite skill"
        }
        return grossProfit.divide(grossLoss, MathContext.DECIMAL64).doubleValue();
    }
}