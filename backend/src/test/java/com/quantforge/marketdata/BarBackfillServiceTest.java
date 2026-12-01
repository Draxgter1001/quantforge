package com.quantforge.marketdata;

import static com.quantforge.marketdata.TestBars.AAPL;
import static com.quantforge.marketdata.TestBars.bar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * The service is tested with in-memory fakes and a fixed clock: no Spring, no HTTP, no
 * database. Every scenario is deterministic and runs in milliseconds.
 */
class BarBackfillServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T15:00:30Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final InMemoryBarRepository repository = new InMemoryBarRepository();
    private final ScriptedSource source = new ScriptedSource();
    private final BarBackfillService service = new BarBackfillService(source, repository, CLOCK);

    @Test
    void storesEveryPageAndReportsTotals() {
        source.pages(
                List.of(bar(t("14:00"), "100"), bar(t("14:01"), "101")),
                List.of(bar(t("14:02"), "102")));

        BackfillResult result = service.backfill(query(t("14:00"), t("14:03")));

        assertThat(result.pages()).isEqualTo(2);
        assertThat(result.bars()).isEqualTo(3);
        assertThat(repository.size()).isEqualTo(3);
        assertThat(repository.savedBatchSizes).containsExactly(2, 1); // one save (transaction) per page
    }

    @Test
    void neverStoresTheBarThatIsStillForming() {
        // At 15:00:30 the 15:00 bar is half-way through its minute; its close isn't final yet.
        source.pages(List.of(bar(t("14:59"), "100"), bar(t("15:00"), "101")));

        service.backfill(query(t("14:59"), t("15:01")));

        assertThat(repository.latestOpenTime(AAPL, Timeframe.M1, DataFeed.IEX)).contains(t("14:59"));
    }

    @Test
    void doesNotAskTheProviderForTheFuture() {
        service.backfill(query(t("14:00"), Instant.parse("2026-11-03T00:00:00Z")));

        assertThat(source.queries).singleElement()
                .satisfies(q -> assertThat(q.to()).isEqualTo(NOW));
    }

    @Test
    void rejectsRangesLongerThanTheMaximum() {
        Instant from = NOW.minus(Duration.ofDays(400));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.backfill(query(from, NOW)))
                .withMessageContaining("range too long");
    }

    @Test
    void catchUpResumesAfterTheNewestStoredBar() {
        repository.saveAll(List.of(bar(t("14:00"), "100"), bar(t("14:30"), "100")));

        service.catchUp(AAPL, Timeframe.M1, DataFeed.IEX, Instant.parse("2020-01-01T00:00:00Z"));

        assertThat(source.queries).singleElement()
                .satisfies(q -> {
                    assertThat(q.from()).isEqualTo(t("14:31")); // high-water mark + one bar
                    assertThat(q.to()).isEqualTo(NOW);
                });
    }

    @Test
    void catchUpSplitsLongGapsIntoBoundedWindows() {
        Instant startIfEmpty = NOW.minus(Duration.ofDays(800));

        service.catchUp(AAPL, Timeframe.M1, DataFeed.IEX, startIfEmpty);

        // 800 days in windows of at most 366: 366 + 366 + 68, contiguous, ending now.
        assertThat(source.queries).hasSize(3);
        assertThat(source.queries.getFirst().from()).isEqualTo(startIfEmpty);
        assertThat(source.queries.getLast().to()).isEqualTo(NOW);
        for (int i = 1; i < source.queries.size(); i++) {
            assertThat(source.queries.get(i).from()).isEqualTo(source.queries.get(i - 1).to());
        }
    }

    @Test
    void pagesSavedBeforeAFailureAreKept() {
        source.pages(List.of(bar(t("14:00"), "100")));
        source.thenFail(new TransientMarketDataException("timeout", null));

        assertThatThrownBy(() -> service.backfill(query(t("14:00"), t("14:10"))))
                .isInstanceOf(TransientMarketDataException.class);

        // Resumability: the completed page survives, and catchUp would continue after it.
        assertThat(repository.size()).isEqualTo(1);
    }

    private static Instant t(String hhmm) {
        return Instant.parse("2026-11-02T" + hhmm + ":00Z");
    }

    private static BarQuery query(Instant from, Instant to) {
        return new BarQuery(AAPL, Timeframe.M1, DataFeed.IEX, from, to);
    }

    /** A hand-written stub source: returns pre-scripted pages and records the queries it receives. */
    private static final class ScriptedSource implements HistoricalBarSource {
        final List<BarQuery> queries = new ArrayList<>();
        private List<List<Bar>> pages = List.of();
        private RuntimeException failure;

        @SafeVarargs
        final void pages(List<Bar>... scripted) {
            this.pages = List.of(scripted);
        }

        void thenFail(RuntimeException e) {
            this.failure = e;
        }

        @Override
        public void fetch(BarQuery query, Consumer<List<Bar>> onPage) {
            queries.add(query);
            pages.forEach(onPage);
            if (failure != null) {
                throw failure;
            }
        }
    }
}