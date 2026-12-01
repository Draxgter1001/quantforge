package com.quantforge.alpaca.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.quantforge.alpaca.AlpacaProperties;
import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.MarketDataException;
import com.quantforge.marketdata.Symbol;
import com.quantforge.marketdata.Timeframe;
import com.quantforge.marketdata.TransientMarketDataException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

/**
 * Unit tests for the adapter. {@link AlpacaDataApi} has a single method, so each test supplies
 * the "API" as a lambda: no HTTP server, no mocking library, and each scenario reads as a script.
 */
class AlpacaHistoricalBarSourceTest {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");
    private static final BarQuery QUERY = new BarQuery(
            new Symbol("AAPL"), Timeframe.M1, DataFeed.IEX, T0, T0.plusSeconds(180));

    private static final AlpacaProperties WITH_KEYS = properties("key", "secret");

    /** Same policy shape as production, but with ~zero delays so tests don't sleep. */
    private static final RetryTemplate FAST_RETRY = new RetryTemplate(RetryPolicy.builder()
            .includes(TransientMarketDataException.class)
            .maxRetries(4)
            .delay(Duration.ofMillis(1))
            .build());

    private final List<List<Bar>> received = new ArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void followsPageTokensUntilTheLastPage() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            calls.incrementAndGet();
            return token == null
                    ? page("p2", bar(T0, "100"))
                    : page(null, bar(T0.plusSeconds(60), "101"));
        };

        source(api, WITH_KEYS).fetch(QUERY, received::add);

        assertThat(calls).hasValue(2);
        assertThat(received).hasSize(2);
        assertThat(received.get(1).getFirst().close()).isEqualByComparingTo("101");
    }

    @Test
    void sendsTheParametersAlpacaExpects() {
        List<String> seen = new ArrayList<>();
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            seen.addAll(List.of(symbol, tf, start, end, String.valueOf(limit), feed, adj, sort));
            return page(null);
        };

        source(api, WITH_KEYS).fetch(QUERY, received::add);

        assertThat(seen).containsExactly("AAPL", "1Min", "2026-11-02T14:30:00Z", "2026-11-02T14:33:00Z",
                "10000", "iex", "split", "asc");
    }

    @Test
    void dropsTheBarAtTheExclusiveEnd() {
        // Alpaca's end is inclusive, so it may return a bar starting exactly at query.to().
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) ->
                page(null, bar(T0, "100"), bar(QUERY.to(), "103"));

        source(api, WITH_KEYS).fetch(QUERY, received::add);

        assertThat(received.getFirst()).extracting(Bar::openTime).containsExactly(T0);
    }

    @Test
    void retriesTransientFailuresThenSucceeds() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            int attempt = calls.incrementAndGet();
            if (attempt == 1) {
                throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests",
                        new HttpHeaders(), new byte[0], null);
            }
            if (attempt == 2) {
                throw HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "Bad Gateway",
                        new HttpHeaders(), new byte[0], null);
            }
            return page(null, bar(T0, "100"));
        };

        source(api, WITH_KEYS).fetch(QUERY, received::add);

        assertThat(calls).hasValue(3);
        assertThat(received).hasSize(1);
    }

    @Test
    void doesNotRetryPermanentFailures() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            calls.incrementAndGet();
            throw HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden",
                    new HttpHeaders(), new byte[0], null);
        };

        assertThatThrownBy(() -> source(api, WITH_KEYS).fetch(QUERY, received::add))
                .isInstanceOf(MarketDataException.class)
                .isNotInstanceOf(TransientMarketDataException.class);
        assertThat(calls).hasValue(1); // a wrong request stays wrong: one attempt only
    }

    @Test
    void givesUpAfterTheRetryBudgetIsSpent() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            calls.incrementAndGet();
            throw HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Unavailable",
                    new HttpHeaders(), new byte[0], null);
        };

        assertThatThrownBy(() -> source(api, WITH_KEYS).fetch(QUERY, received::add))
                .isInstanceOf(TransientMarketDataException.class);
        assertThat(calls).hasValue(5); // 1 attempt + 4 retries
    }

    @Test
    void rejectsInvalidBarsFromTheProvider() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) ->
                page(null, new AlpacaBarsResponse.AlpacaBar(T0, dec("100"), dec("99"), dec("98"), dec("100"), 1));

        assertThatThrownBy(() -> source(api, WITH_KEYS).fetch(QUERY, received::add))
                .isInstanceOf(MarketDataException.class)
                .hasMessageContaining("Invalid bar");
    }

    @Test
    void stopsIfTheProviderRepeatsAPageToken() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> page("same");

        assertThatThrownBy(() -> source(api, WITH_KEYS).fetch(QUERY, received::add))
                .hasMessageContaining("same page token");
    }

    @Test
    void failsClearlyWithoutCredentials() {
        AlpacaDataApi api = (symbol, tf, start, end, limit, feed, adj, sort, token) -> {
            calls.incrementAndGet();
            return page(null);
        };

        assertThatThrownBy(() -> source(api, properties("", "")).fetch(QUERY, received::add))
                .hasMessageContaining("ALPACA_API_KEY_ID");
        assertThat(calls).hasValue(0);
    }

    // ----- helpers -----

    private static AlpacaHistoricalBarSource source(AlpacaDataApi api, AlpacaProperties properties) {
        return new AlpacaHistoricalBarSource(api, () -> { }, FAST_RETRY, properties);
    }

    private static AlpacaProperties properties(String key, String secret) {
        return new AlpacaProperties(key, secret, URI.create("https://paper-api.alpaca.markets"),
                URI.create("https://data.alpaca.markets"), false, new AlpacaProperties.RateLimit(180, 10));
    }

    private static AlpacaBarsResponse page(String nextToken, AlpacaBarsResponse.AlpacaBar... bars) {
        return new AlpacaBarsResponse(List.of(bars), "AAPL", nextToken);
    }

    private static AlpacaBarsResponse.AlpacaBar bar(Instant time, String price) {
        return new AlpacaBarsResponse.AlpacaBar(time, dec(price), dec(price), dec(price), dec(price), 100);
    }

    private static BigDecimal dec(String value) {
        return new BigDecimal(value);
    }
}