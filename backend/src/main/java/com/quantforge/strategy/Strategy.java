package com.quantforge.strategy;

import com.quantforge.marketdata.Bar;

/**
 * A trading strategy: consumes bars one at a time, in time order, and emits a {@link Signal}
 * for each.
 *
 * <p>This interface is the heart of the "same code for backtest and live" design. The backtest
 * engine feeds it historical bars from the database; live trading feeds it bars from Alpaca's
 * stream. The strategy can't tell the difference, so a backtest exercises exactly the code that
 * will trade.
 *
 * <p>Contract for implementations:
 * <ul>
 *   <li><b>Stateful, single-series:</b> an instance tracks one series (its indicators remember
 *       recent bars). Create a fresh instance per run via {@link StrategyDefinition#newInstance()}.</li>
 *   <li><b>Deterministic:</b> the same bars always produce the same signals. No clock, no
 *       randomness, no I/O. That is what makes backtests reproducible and testable.</li>
 *   <li><b>No look-ahead:</b> the decision for bar <i>n</i> may only use bars 0..n. The streaming
 *       API enforces this: bar <i>n+1</i> simply hasn't been passed in yet.</li>
 * </ul>
 *
 * <p>This is the classic <b>Strategy pattern</b> (GoF): interchangeable algorithms behind one
 * interface, so the engine works with any of them.
 */
public interface Strategy {

    /** Processes the next bar and decides what to do at its close. */
    Signal onBar(Bar bar);

    /** How many bars the strategy needs before it can emit anything other than HOLD. */
    int warmUpBars();
}