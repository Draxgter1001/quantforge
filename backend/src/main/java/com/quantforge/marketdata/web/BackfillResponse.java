package com.quantforge.marketdata.web;

import com.quantforge.marketdata.BackfillResult;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Timeframe;
import java.time.Instant;

/** JSON response of a backfill. Flattens {@code Symbol} to a plain string for API clients. */
record BackfillResponse(
        String symbol,
        Timeframe timeframe,
        DataFeed feed,
        Instant from,
        Instant to,
        int pages,
        int bars) {

    static BackfillResponse from(BackfillResult result) {
        return new BackfillResponse(result.symbol().value(), result.timeframe(), result.feed(),
                result.from(), result.to(), result.pages(), result.bars());
    }
}