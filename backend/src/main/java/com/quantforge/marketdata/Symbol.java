package com.quantforge.marketdata;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A ticker symbol such as {@code AAPL} or {@code BRK.B}.
 *
 * <p>This is a <b>value object</b>: defined only by its value, immutable, and valid by
 * construction. Why not just pass {@code String} around?
 * <ul>
 *   <li><b>Type safety:</b> {@code find(Symbol, Timeframe)} can't be called with arguments
 *       swapped or with a random string (avoids "primitive obsession").</li>
 *   <li><b>Validation in one place:</b> every Symbol in the system has already been checked,
 *       so no other code needs to re-validate or normalise it.</li>
 * </ul>
 */
public record Symbol(String value) {

    // Same rule as the CHECK constraint on instrument.symbol (V2 migration).
    private static final Pattern FORMAT = Pattern.compile("^[A-Z][A-Z0-9.]{0,14}$");

    public Symbol {
        Objects.requireNonNull(value, "symbol must not be null");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid symbol: '" + value + "'");
        }
    }

    /**
     * Static factory that normalises user input ("aapl " becomes "AAPL"). The canonical
     * constructor stays strict, so normalisation is an explicit, visible step.
     */
    public static Symbol of(String raw) {
        Objects.requireNonNull(raw, "symbol must not be null");
        return new Symbol(raw.strip().toUpperCase(java.util.Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
