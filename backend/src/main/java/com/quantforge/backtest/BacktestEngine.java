package com.quantforge.backtest;

import com.quantforge.marketdata.Bar;
import com.quantforge.strategy.Signal;
import com.quantforge.strategy.Strategy;
import com.quantforge.strategy.StrategyDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Event-driven backtester: replays bars through a strategy and a simulated broker.
 *
 * <p><b>The order of operations within each bar is the whole point:</b>
 * <ol>
 *   <li><b>Execute</b> the order decided at the previous bar's close, at <i>this</i> bar's open.</li>
 *   <li><b>Mark to market</b> at this bar's close and record the equity point.</li>
 *   <li><b>Decide:</b> show the completed bar to the strategy; its signal becomes the order
 *       for the <i>next</i> bar.</li>
 * </ol>
 * A signal computed from bar n's close can't be filled at bar n's close: by the time you
 * know the close, the bar is over. Filling there is the classic look-ahead bias that makes
 * backtests look better than any live result. Here, the earliest possible fill is bar n+1's
 * open, exactly what a live system could achieve.
 *
 * <p>Stateless and thread-safe: all state lives in local variables of {@link #run}, so one
 * engine can run many backtests in parallel.
 */
public final class BacktestEngine {

    /**
     * Runs a backtest.
     *
     * @param bars one series, oldest first; must contain more bars than the strategy's warm-up
     * @throws IllegalArgumentException if there aren't enough bars to produce a single signal
     */
    public BacktestResult run(StrategyDefinition definition, List<Bar> bars, BacktestConfig config) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(bars, "bars");
        Objects.requireNonNull(config, "config");

        Strategy strategy = definition.newInstance();
        if (bars.size() <= strategy.warmUpBars()) {
            throw new IllegalArgumentException("%s needs more than %d bars to trade, got %d"
                    .formatted(definition.name(), strategy.warmUpBars(), bars.size()));
        }

        SimulatedBroker broker = new SimulatedBroker(config);
        Portfolio portfolio = new Portfolio(config.initialCash());
        List<Fill> fills = new ArrayList<>();
        List<Trade> trades = new ArrayList<>();
        List<EquityPoint> equityCurve = new ArrayList<>(bars.size());
        int ignoredSignals = 0;
        int rejectedOrders = 0;
        int barsInMarket = 0;
        Signal pending = Signal.HOLD;

        for (Bar bar : bars) {
            // 1. Execute yesterday's decision at today's open.
            switch (pending) {
                case Signal.EnterLong enter -> {
                    Optional<Fill> fill = broker.buy(bar.openTime(), bar.open(), portfolio.cash());
                    if (fill.isPresent()) {
                        fills.add(fill.get());
                        portfolio.apply(fill.get());
                    } else {
                        rejectedOrders++;
                    }
                }
                case Signal.ExitLong exit -> {
                    Fill fill = broker.sell(bar.openTime(), bar.open(), portfolio.quantity());
                    fills.add(fill);
                    portfolio.apply(fill).ifPresent(trades::add);
                }
                case Signal.Hold hold -> { }
            }

            // 2. Mark to market at the close.
            equityCurve.add(new EquityPoint(bar.closeTime(), portfolio.equity(bar.close())));
            if (portfolio.isLong()) {
                barsInMarket++;
            }

            // 3. Decide, using only information up to and including this bar.
            Signal signal = strategy.onBar(bar);
            pending = switch (signal) {
                case Signal.EnterLong enter when portfolio.isLong() -> {
                    ignoredSignals++;
                    yield Signal.HOLD;
                }
                case Signal.ExitLong exit when !portfolio.isLong() -> {
                    ignoredSignals++;
                    yield Signal.HOLD;
                }
                default -> signal;
            };
        }
        // A signal on the very last bar stays unexecuted: there is no next open to fill at.

        PerformanceMetrics metrics = MetricsCalculator.compute(config.initialCash(), bars.getFirst().openTime(),
                equityCurve, trades, fills, barsInMarket);
        return new BacktestResult(definition.name(), config, fills, trades, equityCurve, metrics,
                ignoredSignals, rejectedOrders);
    }
}