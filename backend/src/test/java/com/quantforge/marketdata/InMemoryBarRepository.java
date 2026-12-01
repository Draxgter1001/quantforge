package com.quantforge.marketdata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A <b>fake</b>: a real, working implementation of {@link BarRepository}, just in memory.
 *
 * <p>Fakes vs mocks: a mock verifies <i>interactions</i> ("saveAll was called with X"), which
 * couples tests to how the code under test is written. A fake lets tests check <i>outcomes</i>
 * ("these bars are now stored"), so the implementation can be refactored freely. Prefer fakes
 * for ports you own; use mocks at boundaries where outcomes can't be observed.
 *
 * <p>It honours the same contract as the JDBC version (upsert by key, half-open ranges, sorted),
 * which {@code BarRepositoryIT} verifies against the real one.
 */
public class InMemoryBarRepository implements BarRepository {

    private record Key(Symbol symbol, Timeframe timeframe, DataFeed feed) {
    }

    private final Map<Key, TreeMap<Instant, Bar>> series = new java.util.HashMap<>();
    public final List<Integer> savedBatchSizes = new ArrayList<>();

    @Override
    public void saveAll(Collection<Bar> bars) {
        savedBatchSizes.add(bars.size());
        for (Bar bar : bars) {
            series.computeIfAbsent(new Key(bar.symbol(), bar.timeframe(), bar.feed()), k -> new TreeMap<>())
                    .put(bar.openTime(), bar);
        }
    }

    @Override
    public List<Bar> find(Symbol symbol, Timeframe timeframe, DataFeed feed, Instant from, Instant to) {
        return List.copyOf(series.getOrDefault(new Key(symbol, timeframe, feed), new TreeMap<>())
                .subMap(from, true, to, false).values());
    }

    @Override
    public Optional<Instant> latestOpenTime(Symbol symbol, Timeframe timeframe, DataFeed feed) {
        TreeMap<Instant, Bar> bars = series.get(new Key(symbol, timeframe, feed));
        return bars == null || bars.isEmpty() ? Optional.empty() : Optional.of(bars.lastKey());
    }

    public int size() {
        return series.values().stream().mapToInt(Map::size).sum();
    }
}