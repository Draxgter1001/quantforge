package com.quantforge.marketdata.web;

import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.Timeframe;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * JSON body of {@code POST /api/marketdata/backfill}.
 *
 * <p>Two layers of validation, each with its own job:
 * <ul>
 *   <li><b>Bean Validation</b> (annotations, checked by {@code @Valid}) rejects malformed input
 *       before any of our code runs, and reports <i>every</i> invalid field at once.</li>
 *   <li><b>Domain constructors</b> ({@link Symbol}, {@link BarQuery}) enforce the real rules,
 *       whatever the caller: HTTP today, a scheduler or a CLI tomorrow.</li>
 * </ul>
 *
 * @param feed optional; defaults to IEX, the feed available on Alpaca's free plan
 */
record BackfillRequest(
        @NotBlank String symbol,
        @NotNull Timeframe timeframe,
        DataFeed feed,
        @NotNull Instant from,
        @NotNull Instant to) {

    /**
     * Cross-field rule. A single-field annotation can't express "from before to", so a boolean
     * method annotated with {@code @AssertTrue} is validated as a pseudo-property.
     */
    @AssertTrue(message = "from must be before to")
    boolean isRangeOrdered() {
        return from == null || to == null || from.isBefore(to);
    }

    BarQuery toQuery() {
        return new BarQuery(Symbol.of(symbol), timeframe, feed == null ? DataFeed.IEX : feed, from, to);
    }
}