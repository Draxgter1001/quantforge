/**
 * Backtest module: replays stored bars through a strategy and a simulated broker, and
 * measures the result.
 *
 * <p>Depends on {@code marketdata} (bars) and {@code strategy} (what to trade); nothing
 * depends on it yet. The engine, broker, portfolio and metrics are framework-free; only
 * {@link com.quantforge.backtest.BacktestService} touches Spring and the database.
 */
@ApplicationModule(displayName = "Backtest", allowedDependencies = {"marketdata", "strategy"})
package com.quantforge.backtest;

import org.springframework.modulith.ApplicationModule;