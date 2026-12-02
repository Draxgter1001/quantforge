package com.quantforge.strategy;

/**
 * The immutable, parameterised description of a strategy ("SMA crossover, 10 over 30"), as
 * opposed to a running {@link Strategy} instance with its own indicator state.
 *
 * <p>Separating the two is a <b>factory</b>: one definition can create any number of
 * independent instances, e.g. one per symbol, or one per backtest run executing in parallel.
 * Sharing a single stateful instance between runs would mix their indicator histories, and
 * results would depend on which run happened to go first.
 *
 * <p>Definitions are also what gets stored (as JSON) when users save strategies in the UI.
 */
public interface StrategyDefinition {

    /** Human-readable name including parameters, e.g. "SMA crossover 10/30". */
    String name();

    /** Creates a new strategy instance with fresh state. */
    Strategy newInstance();
}