package com.quantforge.alpaca.internal;

import com.quantforge.alpaca.AlpacaProperties;
import com.quantforge.common.resilience.RateLimiter;
import com.quantforge.marketdata.Bar;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.HistoricalBarSource;
import com.quantforge.marketdata.MarketDataException;
import com.quantforge.marketdata.TransientMarketDataException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Adapter: implements the market data module's {@link HistoricalBarSource} port with Alpaca.
 *
 * <p>Responsibilities, each a separate concern:
 * <ol>
 *   <li><b>Pagination:</b> follows {@code next_page_token} until the range is exhausted.</li>
 *   <li><b>Rate limiting:</b> every HTTP call, retries included, takes a permit first.</li>
 *   <li><b>Retry with classification:</b> transient failures (I/O, 429, 5xx) are retried with
 *       exponential backoff; permanent ones (401, 403, 422) fail immediately, because retrying
 *       a request that is wrong will only be wrong again, and burns quota doing it.</li>
 *   <li><b>Translation:</b> Alpaca DTOs become validated domain {@link Bar}s, and Alpaca's
 *       inclusive {@code end} becomes our half-open {@code [from, to)}.</li>
 * </ol>
 *
 * <p>Retrying is only safe because this is a GET: reading is <b>idempotent</b>. Retrying a
 * non-idempotent call (placing an order) needs much more care: a timeout doesn't tell you
 * whether the order was placed. More on that in the trading phase.
 */
class AlpacaHistoricalBarSource implements HistoricalBarSource {

    static final int PAGE_LIMIT = 10_000;      // Alpaca's maximum page size: fewer calls per range
    static final String ADJUSTMENT = "split";  // see learning notes: why split-adjusted prices
    static final String SORT = "asc";

    private final AlpacaDataApi api;
    private final RateLimiter rateLimiter;
    private final RetryTemplate retryTemplate;
    private final AlpacaProperties properties;

    AlpacaHistoricalBarSource(AlpacaDataApi api, RateLimiter rateLimiter,
                              RetryTemplate retryTemplate, AlpacaProperties properties) {
        this.api = api;
        this.rateLimiter = rateLimiter;
        this.retryTemplate = retryTemplate;
        this.properties = properties;
    }

    @Override
    public void fetch(BarQuery query, Consumer<List<Bar>> onPage) {
        if (!properties.hasCredentials()) {
            throw new MarketDataException(
                    "Alpaca credentials are not configured: set ALPACA_API_KEY_ID and ALPACA_API_SECRET_KEY");
        }
        String pageToken = null;
        do {
            String token = pageToken; // lambdas may only capture effectively final variables
            AlpacaBarsResponse page = retryTemplate.invoke(() -> requestPage(query, token));

            List<Bar> bars = page.bars().stream()
                    .filter(bar -> bar.time().isBefore(query.to())) // Alpaca's end is inclusive; ours isn't
                    .map(bar -> toDomain(query, bar))
                    .toList();
            if (!bars.isEmpty()) {
                onPage.accept(bars);
            }

            String next = page.nextPageToken();
            if (next != null && next.equals(token)) {
                // Defensive: a provider bug returning the same token would loop forever.
                throw new MarketDataException("Alpaca returned the same page token twice: " + next);
            }
            pageToken = next;
        } while (pageToken != null && !pageToken.isBlank());
    }

    /** One HTTP call, with failures sorted into transient (retry) and permanent (don't). */
    private AlpacaBarsResponse requestPage(BarQuery query, @Nullable String pageToken) {
        rateLimiter.acquire();
        try {
            return Objects.requireNonNull(api.getBars(
                    query.symbol().value(),
                    query.timeframe().alpacaCode(),
                    query.from().toString(),   // Instant.toString() is ISO 8601 / RFC 3339 in UTC
                    query.to().toString(),
                    PAGE_LIMIT,
                    query.feed().name().toLowerCase(Locale.ROOT),
                    ADJUSTMENT,
                    SORT,
                    pageToken), "empty response body from Alpaca");
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw new TransientMarketDataException("Rate limited by Alpaca (HTTP 429)", e);
        } catch (HttpServerErrorException e) {
            throw new TransientMarketDataException("Alpaca server error " + e.getStatusCode(), e);
        } catch (ResourceAccessException e) {
            // I/O failures: connect timeout, read timeout, connection reset, DNS.
            throw new TransientMarketDataException("Could not reach Alpaca: " + e.getMessage(), e);
        } catch (RestClientResponseException e) {
            // Any other 4xx: our request (or credentials) is wrong. Retrying can't fix it.
            throw new MarketDataException("Alpaca rejected the request with " + e.getStatusCode()
                    + ": " + e.getResponseBodyAsString(), e);
        }
    }

    private static Bar toDomain(BarQuery query, AlpacaBarsResponse.AlpacaBar bar) {
        try {
            return new Bar(query.symbol(), query.timeframe(), query.feed(), bar.time(),
                    bar.open(), bar.high(), bar.low(), bar.close(), bar.volume());
        } catch (IllegalArgumentException | NullPointerException e) {
            // External data is validated at the boundary, like user input. Fail loudly, with
            // context, rather than store a bar that breaks every backtest that reads it.
            throw new MarketDataException("Invalid bar from Alpaca for %s at %s: %s"
                    .formatted(query.symbol(), bar.time(), e.getMessage()), e);
        }
    }
}