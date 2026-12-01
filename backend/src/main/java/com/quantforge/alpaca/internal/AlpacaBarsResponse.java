package com.quantforge.alpaca.internal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One page of Alpaca's bars response, as Alpaca sends it.
 *
 * <p>These DTOs (data transfer objects) mirror the provider's JSON, short field names
 * included. They never leave the {@code alpaca} module: the adapter converts them to
 * {@code Bar}. This translation boundary is an <b>anti-corruption layer</b>. If Alpaca renames
 * a field, only this file changes; our domain model never takes the shape of a vendor's API.
 *
 * <p>{@code @JsonIgnoreProperties(ignoreUnknown = true)} is the <b>tolerant reader</b> pattern:
 * read only the fields you need and ignore the rest (here {@code n}, {@code vw}, and anything
 * Alpaca adds later), so an additive API change can't break us.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AlpacaBarsResponse(
        @Nullable List<AlpacaBar> bars,
        @Nullable String symbol,
        @JsonProperty("next_page_token") @Nullable String nextPageToken) {

    public AlpacaBarsResponse {
        bars = bars == null ? List.of() : bars; // Alpaca sends "bars": null when there's no data
    }

    /**
     * One bar. Prices map to BigDecimal: Jackson builds it from the JSON number's text, so
     * 187.32 stays exactly 187.32 and never passes through a double.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlpacaBar(
            @JsonProperty("t") Instant time,
            @JsonProperty("o") BigDecimal open,
            @JsonProperty("h") BigDecimal high,
            @JsonProperty("l") BigDecimal low,
            @JsonProperty("c") BigDecimal close,
            @JsonProperty("v") long volume) {
    }
}