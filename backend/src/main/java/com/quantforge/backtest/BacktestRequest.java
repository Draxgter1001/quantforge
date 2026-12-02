package com.quantforge.backtest;

import com.quantforge.marketdata.BarQuery;
import com.quantforge.strategy.StrategyDefinition;
import java.util.Objects;

/**
 * What to backtest: which stored series and range, which strategy, under which assumptions.
 */
public record BacktestRequest(BarQuery data, StrategyDefinition strategy, BacktestConfig config) {

    public BacktestRequest {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(config, "config");
    }
}