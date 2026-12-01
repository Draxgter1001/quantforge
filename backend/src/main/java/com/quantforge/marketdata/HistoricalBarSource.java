package com.quantforge.marketdata;

import java.util.List;
import java.util.function.Consumer;

/**
 * Port: somewhere historical bars can be downloaded from.
 *
 * <p>The port is defined <i>here</i>, in the module that needs it, and implemented by the
 * {@code alpaca} module. So the dependency points from infrastructure (Alpaca) to the domain
 * (market data), never the other way round: the essence of ports and adapters. Adding another
 * provider means another adapter; nothing in this module changes.
 *
 * <p>Pagination is a vendor detail, so it doesn't leak through this interface. Implementations
 * hand over one page at a time through a callback, which lets callers process (save) each page
 * as it arrives, with constant memory however long the range.
 */
public interface HistoricalBarSource {

    /**
     * Streams all bars of the query, oldest first, in pages.
     *
     * <p>Contract: every bar lies within {@code [query.from(), query.to())} and belongs to the
     * queried series; pages are non-empty and in time order.
     *
     * @throws TransientMarketDataException the provider is temporarily unavailable (retries exhausted)
     * @throws MarketDataException          the provider rejected the request, or sent invalid data
     */
    void fetch(BarQuery query, Consumer<List<Bar>> onPage);
}