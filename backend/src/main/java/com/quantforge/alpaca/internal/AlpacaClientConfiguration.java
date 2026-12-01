package com.quantforge.alpaca.internal;

import com.quantforge.alpaca.AlpacaProperties;
import com.quantforge.common.resilience.TokenBucketRateLimiter;
import com.quantforge.marketdata.HistoricalBarSource;
import com.quantforge.marketdata.TransientMarketDataException;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * Wires the Alpaca adapter together: the module's <b>composition root</b>.
 *
 * <p>All construction decisions (timeouts, auth headers, limits, retry policy) live here, and
 * the adapter class just receives finished collaborators through its constructor. That keeps
 * the adapter free of configuration logic, and lets tests build it with fakes in one line.
 *
 * <p>Only one bean is exported, typed as the port ({@link HistoricalBarSource}). The rate
 * limiter, retry template and API proxy are created here and not registered as beans, so no
 * other code can accidentally share Alpaca's rate limit or retry policy.
 */
@Configuration(proxyBeanMethods = false)
class AlpacaClientConfiguration {

    @Bean
    HistoricalBarSource alpacaHistoricalBarSource(RestClient.Builder restClientBuilder, AlpacaProperties properties) {
        AlpacaDataApi api = createDataApi(restClientBuilder, properties);

        var rateLimiter = new TokenBucketRateLimiter(
                properties.rateLimit().permitsPerMinute(), Duration.ofMinutes(1), properties.rateLimit().burst());

        return new AlpacaHistoricalBarSource(api, rateLimiter, retryTemplate(), properties);
    }

    /**
     * Exponential backoff with jitter: waits of roughly 0.5s, 1s, 2s, 4s (capped at 10s), each
     * shifted by a random amount.
     * <ul>
     *   <li><b>Exponential:</b> a struggling server gets progressively more breathing room.</li>
     *   <li><b>Jitter:</b> without it, many clients that failed together retry together, in
     *       synchronised waves (the "thundering herd"), and knock the server over again.</li>
     *   <li><b>Bounded:</b> after 4 retries we give up and report the failure.</li>
     * </ul>
     */
    static RetryTemplate retryTemplate() {
        return new RetryTemplate(RetryPolicy.builder()
                .includes(TransientMarketDataException.class)
                .maxRetries(4)
                .delay(Duration.ofMillis(500))
                .multiplier(2)
                .maxDelay(Duration.ofSeconds(10))
                .jitter(Duration.ofMillis(250))
                .build());
    }

    /**
     * Builds the RestClient behind the HTTP interface.
     *
     * <p>We start from Boot's auto-configured {@code RestClient.Builder} (rather than
     * {@code RestClient.builder()}), so Boot's JSON mapper and HTTP metrics/tracing apply.
     *
     * <p><b>Timeouts are mandatory.</b> The default is to wait forever: one hung connection would
     * block a backfill indefinitely. Connect timeout = how long to establish TCP + TLS; read
     * timeout = how long to wait for the response. A page of 10,000 bars can take a few seconds,
     * hence the larger read timeout.
     */
    private static AlpacaDataApi createDataApi(RestClient.Builder builder, AlpacaProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(30));

        RestClient restClient = builder
                .baseUrl(properties.dataUrl().toString())
                .requestFactory(requestFactory)
                .defaultHeader("APCA-API-KEY-ID", nullToEmpty(properties.keyId()))
                .defaultHeader("APCA-API-SECRET-KEY", nullToEmpty(properties.secretKey()))
                .build();

        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(AlpacaDataApi.class);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}