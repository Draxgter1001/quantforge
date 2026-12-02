/**
 * Alpaca integration module: adapters that implement other modules' ports with Alpaca's APIs.
 *
 * <p>Dependencies point <i>into</i> the domain: this module depends on {@code marketdata}
 * (whose {@code HistoricalBarSource} port it implements), never the other way round.
 */
@ApplicationModule(displayName = "Alpaca Integration", allowedDependencies = {"marketdata", "common"})
package com.quantforge.alpaca;

import org.springframework.modulith.ApplicationModule;