package com.quantforge.backtest;

import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.BarRepository;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Application service: loads stored bars and runs the engine.
 *
 * <p>The split mirrors increment 2: this class does I/O and orchestration, while
 * {@link BacktestEngine} is pure computation with no Spring and no database. The engine is
 * therefore tested with in-memory bars in milliseconds, and this service only needs a test
 * of its own small amount of logic.
 *
 * <p>Backtests read <b>only from our database</b>, never from Alpaca. They are fast, cost no
 * API quota, and are reproducible: the same request gives the same result for as long as the
 * stored data doesn't change.
 */
@Service
public class BacktestService {

    private static final Logger log = LoggerFactory.getLogger(BacktestService.class);

    /**
     * About ten years. The whole series is held in memory, and this bounds it: ten years of
     * daily bars is ~2,500 rows, ten years of minute bars ~1,000,000 (tens of MB). A streaming
     * repository read would lift the limit; not needed yet.
     */
    public static final Duration MAX_RANGE = Duration.ofDays(3_660);

    private final BarRepository barRepository;
    private final BacktestEngine engine = new BacktestEngine();

    public BacktestService(BarRepository barRepository) {
        this.barRepository = barRepository;
    }

    public BacktestResult run(BacktestRequest request) {
        BarQuery data = request.data();
        if (data.duration().compareTo(MAX_RANGE) > 0) {
            throw new IllegalArgumentException("backtest range too long: at most %d days"
                    .formatted(MAX_RANGE.toDays()));
        }

        List<Bar> bars = barRepository.find(data.symbol(), data.timeframe(), data.feed(), data.from(), data.to());
        if (bars.isEmpty()) {
            throw new IllegalArgumentException("no stored %s %s %s bars in [%s, %s): run a backfill first"
                    .formatted(data.symbol(), data.timeframe(), data.feed(), data.from(), data.to()));
        }

        long started = System.nanoTime();
        BacktestResult result = engine.run(request.strategy(), bars, request.config());
        log.info("Backtest {} on {} {} ({} bars): {} trades, total return {}, in {} ms",
                result.strategyName(), data.symbol(), data.timeframe(), bars.size(),
                result.metrics().tradeCount(), "%.2f%%".formatted(result.metrics().totalReturn() * 100),
                (System.nanoTime() - started) / 1_000_000);
        return result;
    }
}