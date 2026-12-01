package com.quantforge.marketdata;

/**
 * A market data provider failed in a way retrying won't fix: bad credentials, an invalid
 * request, or invalid data in the response.
 *
 * <p>Unchecked on purpose: callers can rarely recover at the call site, so a checked exception
 * would only force boilerplate {@code throws} clauses through every layer. It is handled once,
 * at the edge (HTTP handler, job runner).
 */
public class MarketDataException extends RuntimeException {

    public MarketDataException(String message) {
        super(message);
    }

    public MarketDataException(String message, Throwable cause) {
        super(message, cause);
    }
}