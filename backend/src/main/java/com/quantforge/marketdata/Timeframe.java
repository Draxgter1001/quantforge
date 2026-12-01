package com.quantforge.marketdata;

import java.time.Duration;

/**
 * The period one bar covers.
 *
 * <p>An enum, not a free-form {@code Duration}, because only these periods are stored and
 * supported by the data provider. Each constant carries its own data (duration and the
 * provider's code), so callers never need a {@code switch} to look them up.
 */
public enum Timeframe {
    M1(Duration.ofMinutes(1), "1Min"),
    M5(Duration.ofMinutes(5), "5Min"),
    M15(Duration.ofMinutes(15), "15Min"),
    H1(Duration.ofHours(1), "1Hour"),
    D1(Duration.ofDays(1), "1Day");

    private final Duration duration;
    private final String alpacaCode;

    Timeframe(Duration duration, String alpacaCode) {
        this.duration = duration;
        this.alpacaCode = alpacaCode;
    }

    /** Nominal length of one bar. For D1 this is a calendar day, not a trading session. */
    public Duration duration() {
        return duration;
    }

    /**
     * The code the Alpaca API expects ({@code timeframe=1Min}). Kept here for now; if a second
     * provider is added, this mapping moves into each provider's adapter, so the domain
     * doesn't know about any vendor.
     */
    public String alpacaCode() {
        return alpacaCode;
    }
}
