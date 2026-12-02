/**
 * Market data module: bars, their storage, and ingestion from historical data sources.
 *
 * <p><b>Public API</b> = the types in this package (Bar, BarRepository, HistoricalBarSource,
 * BarBackfillService, ...). Sub-packages ({@code internal}, {@code web}) are private to the
 * module, and Spring Modulith fails the build if another module reaches into them.
 *
 * <p>{@code allowedDependencies = {}}: market data is a foundation module and depends on no
 * other application module. Anything that needs it depends on it, never the reverse.
 */
@ApplicationModule(displayName = "Market Data", allowedDependencies = {})
package com.quantforge.marketdata;

import org.springframework.modulith.ApplicationModule;