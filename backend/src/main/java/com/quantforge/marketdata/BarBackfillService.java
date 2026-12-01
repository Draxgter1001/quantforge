package com.quantforge.marketdata;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Downloads bars from a {@link HistoricalBarSource} into the {@link BarRepository}.
 *
 * <p>This is an <b>application service</b>: it orchestrates the use case (fetch, filter, store)
 * but holds no business rules of its own and no technology details. It depends only on two
 * ports, so it is unit-tested with in-memory fakes: no HTTP, no database.
 *
 * <p>Two use cases:
 * <ul>
 *   <li>{@link #backfill}: load an explicit range. Safe to repeat, because saving is idempotent.</li>
 *   <li>{@link #catchUp}: load everything newer than what's stored (a <i>high-water mark</i>).
 *       This is what a scheduled job calls; after a crash it simply resumes.</li>
 * </ul>
 */
@Service
public class BarBackfillService {

    private static final Logger log = LoggerFactory.getLogger(BarBackfillService.class);

    /** Upper bound for one request, so a single call can't run for hours or exhaust a quota. */
    public static final Duration MAX_RANGE = Duration.ofDays(366);

    private final HistoricalBarSource source;
    private final BarRepository repository;
    private final Clock clock;

    public BarBackfillService(HistoricalBarSource source, BarRepository repository, Clock clock) {
        this.source = source;
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Fetches and stores the bars of {@code query}.
     *
     * <p>Two deliberate restrictions:
     * <ul>
     *   <li>The range is cut off at "now": there is no data from the future.</li>
     *   <li><b>Only completed bars are stored.</b> The bar for the current minute is still
     *       forming; its close and volume will change. Storing it would let a backtest read
     *       values that never existed as a final bar.</li>
     * </ul>
     *
     * <p>Each page is saved in its own transaction (inside {@code saveAll}), not one transaction
     * for the whole range. If page 7 of 12 fails, pages 1 to 6 are kept, and {@link #catchUp}
     * continues from there. One huge transaction would throw away all completed work, and
     * would hold locks and memory for the entire download.
     */
    public BackfillResult backfill(BarQuery query) {
        if (query.duration().compareTo(MAX_RANGE) > 0) {
            throw new IllegalArgumentException("range too long: at most %d days per request, got %d"
                    .formatted(MAX_RANGE.toDays(), query.duration().toDays()));
        }
        Instant now = clock.instant();
        if (!query.from().isBefore(now)) {
            return BackfillResult.nothingToDo(query.symbol(), query.timeframe(), query.feed(), query.from());
        }
        BarQuery bounded = query.to().isAfter(now) ? query.withRange(query.from(), now) : query;

        Progress progress = new Progress();
        source.fetch(bounded, page -> {
            List<Bar> completed = page.stream()
                    .filter(bar -> !bar.closeTime().isAfter(now))
                    .toList();
            if (!completed.isEmpty()) {
                repository.saveAll(completed);
                progress.record(completed.size());
            }
        });

        var result = new BackfillResult(bounded.symbol(), bounded.timeframe(), bounded.feed(),
                bounded.from(), bounded.to(), progress.pages, progress.bars);
        log.info("Backfilled {} {} {} [{}, {}): {} bars in {} pages", result.symbol(), result.timeframe(),
                result.feed(), result.from(), result.to(), result.bars(), result.pages());
        return result;
    }

    /**
     * Loads every bar newer than the newest stored one, up to now.
     *
     * <p>Long gaps are split into windows of at most {@link #MAX_RANGE}, so this method can
     * close a gap of any size while every individual request stays bounded.
     *
     * @param startIfEmpty where to start when the series has no bars yet
     */
    public BackfillResult catchUp(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant startIfEmpty) {
        Instant now = clock.instant();
        Instant from = repository.latestOpenTime(symbol, timeframe, feed)
                .map(latest -> latest.plus(timeframe.duration()))
                .orElse(startIfEmpty);

        BackfillResult total = BackfillResult.nothingToDo(symbol, timeframe, feed, from);
        Instant windowStart = from;
        while (windowStart.isBefore(now)) {
            Instant windowEnd = earliest(windowStart.plus(MAX_RANGE), now);
            total = total.plus(backfill(new BarQuery(symbol, timeframe, feed, windowStart, windowEnd)));
            windowStart = windowEnd;
        }
        return total;
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    /** Mutable counters for use inside the page callback (lambdas can't reassign local variables). */
    private static final class Progress {
        private int pages;
        private int bars;

        void record(int barsInPage) {
            pages++;
            bars += barsInPage;
        }
    }
}