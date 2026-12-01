package com.quantforge.marketdata.web;

import com.quantforge.marketdata.BarBackfillService;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.BarRepository;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.Timeframe;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP entry points for market data.
 *
 * <p>A controller is a thin <b>adapter</b> on the inbound side: parse and validate the request,
 * call the application service, map the result to a response DTO. No business logic lives here,
 * which is why it needs only a slice test with the service mocked.
 *
 * <p>Requests and responses are dedicated records ({@link BackfillRequest}, {@link BarResponse}),
 * not domain types. The JSON contract can then stay stable while the domain model evolves,
 * and the domain never carries JSON annotations.
 */
@RestController
@RequestMapping("/api/marketdata")
class MarketDataController {

    private final BarBackfillService backfillService;
    private final BarRepository barRepository;

    MarketDataController(BarBackfillService backfillService, BarRepository barRepository) {
        this.backfillService = backfillService;
        this.barRepository = barRepository;
    }

    /**
     * Downloads bars for a range and stores them. Synchronous, and bounded by
     * {@link BarBackfillService#MAX_RANGE}. Longer jobs belong in a background job with a
     * 202 Accepted response and a status URL; we'll add that when ingestion becomes scheduled.
     *
     * <p>POST, not GET, because it changes server state. It is still safe to repeat (idempotent).
     */
    @PostMapping("/backfill")
    BackfillResponse backfill(@Valid @RequestBody BackfillRequest request) {
        return BackfillResponse.from(backfillService.backfill(request.toQuery()));
    }

    /** Stored bars for one series, oldest first. Reads only from our database, never from Alpaca. */
    @GetMapping("/bars")
    List<BarResponse> bars(
            @RequestParam String symbol,
            @RequestParam Timeframe timeframe,
            @RequestParam(defaultValue = "IEX") DataFeed feed,
            @RequestParam Instant from,
            @RequestParam Instant to) {
        var query = new BarQuery(Symbol.of(symbol), timeframe, feed, from, to);
        if (query.duration().compareTo(BarBackfillService.MAX_RANGE) > 0) {
            throw new IllegalArgumentException(
                    "range too long: at most %d days per request".formatted(BarBackfillService.MAX_RANGE.toDays()));
        }
        return barRepository.find(query.symbol(), query.timeframe(), query.feed(), query.from(), query.to())
                .stream()
                .map(BarResponse::from)
                .toList();
    }
}