package com.quantforge.marketdata;

import java.time.Instant;

/**
 * What a backfill did: the range it actually covered (it may be shorter than requested, see
 * {@link BarBackfillService}), how many provider pages it read and how many bars it stored.
 */
public record BackfillResult(
        Symbol symbol,
        Timeframe timeframe,
        DataFeed feed,
        Instant from,
        Instant to,
        int pages,
        int bars) {

    static BackfillResult nothingToDo(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant at) {
        return new BackfillResult(symbol, timeframe, feed, at, at, 0, 0);
    }

    BackfillResult plus(BackfillResult other) {
        return new BackfillResult(symbol, timeframe, feed, from, other.to, pages + other.pages, bars + other.bars);
    }
}