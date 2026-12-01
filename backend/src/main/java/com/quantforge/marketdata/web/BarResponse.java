package com.quantforge.marketdata.web;

import com.quantforge.marketdata.Bar;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * One bar as the chart UI needs it. Symbol, timeframe and feed are omitted: the client asked
 * for one series, so repeating them on every one of thousands of rows would only waste bytes.
 *
 * <p>Prices are JSON numbers here: the chart only displays them. Amounts that get summed or
 * compared on the client (cash, P&amp;L) will be sent as strings, because JavaScript numbers are
 * binary doubles.
 */
record BarResponse(Instant time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {

    static BarResponse from(Bar bar) {
        return new BarResponse(bar.openTime(), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume());
    }
}