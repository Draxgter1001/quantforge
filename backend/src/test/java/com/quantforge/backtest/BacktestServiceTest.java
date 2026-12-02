package com.quantforge.backtest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import org.junit.jupiter.api.Test;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.InMemoryBarRepository;
import com.quantforge.marketdata.TestBars;
import com.quantforge.marketdata.Timeframe;
import com.quantforge.strategy.SmaCrossover;

/**
 * The service's own logic is small: range check, load, "no data" check, delegate. The fake
 * repository from the market data tests is reused, so no database or Spring context is needed.
 */
class BacktestServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");

    private final InMemoryBarRepository repository = new InMemoryBarRepository();
    private final BacktestService service = new BacktestService(repository);

    @Test
    void runsTheEngineOnStoredBars() {
        List<Bar> bars = new ArrayList<>();
        double[] closes = {10, 9, 8, 7, 8, 9, 10, 9, 8, 7, 8};
        for (int i = 0; i < closes.length; i++) {
            bars.add(TestBars.bar(T0.plusSeconds(60L * i), String.valueOf(closes[i])));
        }
        repository.saveAll(bars);

        BacktestResult result = service.run(request(T0, T0.plusSeconds(60L * closes.length)));

        assertThat(result.strategyName()).isEqualTo("SMA crossover 2/3");
        assertThat(result.equityCurve()).hasSize(closes.length);
        assertThat(result.trades()).hasSize(1); // enter after bar 5's cross up, exit after bar 8's cross down
    }

    @Test
    void explainsWhatToDoWhenNoBarsAreStored() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.run(request(T0, T0.plusSeconds(3600))))
                .withMessageContaining("run a backfill first");
    }

    @Test
    void rejectsRangesBeyondTheMemoryBound() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.run(request(T0.minus(Duration.ofDays(4_000)), T0)))
                .withMessageContaining("too long");
    }

    private static BacktestRequest request(Instant from, Instant to) {
        return new BacktestRequest(new BarQuery(TestBars.AAPL, Timeframe.M1, DataFeed.IEX, from, to),
                new SmaCrossover(2, 3), BacktestConfig.defaults());
    }
}