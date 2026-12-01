package com.quantforge.alpaca.internal;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Alpaca's market data REST API, declared as a Java interface (an <b>HTTP service client</b>).
 *
 * <p>We write no implementation. At startup Spring's {@code HttpServiceProxyFactory} creates a
 * dynamic proxy: each call turns the annotations and arguments into an HTTP request, sends it
 * through a {@code RestClient}, and deserialises the JSON body into the return type.
 *
 * <p>The interface describes the API exactly as Alpaca defines it (string parameters,
 * snake_case names). Translating to our domain types is the adapter's job, not this
 * interface's. Keeping the two separate means this file can be checked line by line against
 * Alpaca's documentation.
 *
 * <p>A single-method interface also makes the adapter trivial to unit test: a lambda can
 * stand in for the whole API.
 */
@HttpExchange("/v2/stocks")
public interface AlpacaDataApi {

    /**
     * Historical bars for one symbol. {@code start} and {@code end} are both <b>inclusive</b>
     * RFC 3339 timestamps; {@code limit} is 1 to 10,000 bars per page.
     */
    @GetExchange("/{symbol}/bars")
    AlpacaBarsResponse getBars(
            @PathVariable("symbol") String symbol,
            @RequestParam("timeframe") String timeframe,
            @RequestParam("start") String start,
            @RequestParam("end") String end,
            @RequestParam("limit") int limit,
            @RequestParam("feed") String feed,
            @RequestParam("adjustment") String adjustment,
            @RequestParam("sort") String sort,
            @RequestParam(name = "page_token", required = false) @Nullable String pageToken);
}