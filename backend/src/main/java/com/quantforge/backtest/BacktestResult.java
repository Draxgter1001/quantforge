package com.quantforge.backtest;

import java.util.List;

/**
 * Everything a backtest produced: what happened (fills, trades, equity curve), how good it was
 * (metrics), and how much of the strategy's intent couldn't be carried out.
 *
 * @param ignoredSignals entries while already long, or exits while flat. Normal for some
 *                       strategies, but a high count can reveal a logic bug.
 * @param rejectedOrders entries that couldn't afford a single share
 */
public record BacktestResult(
        String strategyName,
        BacktestConfig config,
        List<Fill> fills,
        List<Trade> trades,
        List<EquityPoint> equityCurve,
        PerformanceMetrics metrics,
        int ignoredSignals,
        int rejectedOrders) {

    public BacktestResult {
        // Defensive copies: the result is a value, and nobody can modify it after the fact.
        fills = List.copyOf(fills);
        trades = List.copyOf(trades);
        equityCurve = List.copyOf(equityCurve);
    }
}