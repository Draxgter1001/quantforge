package com.quantforge.backtest;

import java.math.BigDecimal;

/**
 * Summary statistics of a backtest.
 *
 * <p>Money stays {@code BigDecimal}; ratios are {@code double} (statistics, not accounting).
 * Some ratios are mathematically undefined in some situations; they are {@code null} rather
 * than a misleading 0, NaN or infinity (which JSON can't even represent).
 *
 * @param totalReturn  final / initial - 1
 * @param cagr         compound annual growth rate; null for periods under 30 days, where
 *                     annualising would wildly exaggerate (a 2% week "is" 180% a year)
 * @param maxDrawdown  largest peak-to-trough fall of the equity curve, as a positive fraction
 * @param sharpe       annualised Sharpe ratio of daily returns (risk-free rate 0); null with
 *                     fewer than two daily returns or zero volatility
 * @param winRate      share of closed trades with positive net P&amp;L; null with no trades
 * @param profitFactor gross profit / gross loss; null with no losing trades (undefined)
 * @param exposure     share of bars during which a position was held
 */
public record PerformanceMetrics(
        BigDecimal initialEquity,
        BigDecimal finalEquity,
        double totalReturn,
        Double cagr,
        double maxDrawdown,
        Double sharpe,
        int tradeCount,
        Double winRate,
        Double profitFactor,
        BigDecimal totalFees,
        double exposure) {
}