package com.quantforge.marketdata;

/**
 * A market data provider failed in a way that may succeed if retried: timeouts, connection
 * resets, HTTP 429 (rate limited) and 5xx responses.
 *
 * <p>Making "transient" a distinct type lets retry logic be declared by type
 * ({@code RetryPolicy.builder().includes(TransientMarketDataException.class)}) instead of
 * inspecting status codes in several places.
 */
public class TransientMarketDataException extends MarketDataException {

    public TransientMarketDataException(String message, Throwable cause) {
        super(message, cause);
    }
}