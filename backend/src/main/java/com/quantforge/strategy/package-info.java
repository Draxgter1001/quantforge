/**
 * Strategy module: signals, the Strategy abstraction, and concrete strategies.
 *
 * <p>Deliberately framework-free. Nothing here imports Spring, a database or HTTP. Strategies
 * are pure functions of the bars they've seen, which is what makes them deterministic,
 * unit-testable in microseconds, and reusable for backtesting and live trading alike.
 *
 * <p>May only depend on {@code marketdata} (for {@code Bar}).
 */
@ApplicationModule(displayName = "Strategy", allowedDependencies = "marketdata")
package com.quantforge.strategy;

import org.springframework.modulith.ApplicationModule;