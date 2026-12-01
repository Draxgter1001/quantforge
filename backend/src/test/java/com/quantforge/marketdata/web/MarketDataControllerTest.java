package com.quantforge.marketdata.web;

import static com.quantforge.marketdata.TestBars.AAPL;
import static com.quantforge.marketdata.TestBars.bar;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantforge.marketdata.BackfillResult;
import com.quantforge.marketdata.BarBackfillService;
import com.quantforge.marketdata.BarQuery;
import com.quantforge.marketdata.BarRepository;
import com.quantforge.marketdata.DataFeed;
import com.quantforge.marketdata.Timeframe;
import com.quantforge.marketdata.TransientMarketDataException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * A <b>slice test</b>: {@code @WebMvcTest} starts only the web layer (controllers, advice,
 * JSON, validation), not the database or Alpaca. It checks what a unit test can't: URL
 * mapping, JSON (de)serialisation, validation and error responses, through a mock servlet.
 *
 * <p>The controller's collaborators are replaced with Mockito mocks ({@code @MockitoBean}).
 * Mocks fit here because we test the controller's contract with them: given this request,
 * it calls the service with this query.
 */
@WebMvcTest(MarketDataController.class)
class MarketDataControllerTest {

    private static final Instant FROM = Instant.parse("2026-11-02T14:30:00Z");
    private static final Instant TO = Instant.parse("2026-11-02T15:30:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    BarBackfillService backfillService;

    @MockitoBean
    BarRepository barRepository;

    @Test
    void backfillNormalisesTheRequestAndReturnsTheResult() throws Exception {
        when(backfillService.backfill(any()))
                .thenReturn(new BackfillResult(AAPL, Timeframe.M1, DataFeed.IEX, FROM, TO, 1, 60));

        mvc.perform(post("/api/marketdata/backfill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol": " aapl ", "timeframe": "M1",
                                 "from": "2026-11-02T14:30:00Z", "to": "2026-11-02T15:30:00Z"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value("AAPL"))
                .andExpect(jsonPath("$.bars").value(60));

        // Symbol normalised, feed defaulted to IEX.
        verify(backfillService).backfill(new BarQuery(AAPL, Timeframe.M1, DataFeed.IEX, FROM, TO));
    }

    @Test
    void invalidRequestsGetAProblemDetailAndNeverReachTheService() throws Exception {
        mvc.perform(post("/api/marketdata/backfill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol": "AAPL",
                                 "from": "2026-11-02T15:30:00Z", "to": "2026-11-02T14:30:00Z"}
                                """)) // timeframe missing, and from after to
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(backfillService);
    }

    @Test
    void transientUpstreamFailureMapsTo503() throws Exception {
        when(backfillService.backfill(any()))
                .thenThrow(new TransientMarketDataException("timeout", null));

        mvc.perform(post("/api/marketdata/backfill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol": "AAPL", "timeframe": "M1",
                                 "from": "2026-11-02T14:30:00Z", "to": "2026-11-02T15:30:00Z"}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Market data provider unavailable"));
    }

    @Test
    void barsAreReturnedAsACompactSeries() throws Exception {
        when(barRepository.find(AAPL, Timeframe.M1, DataFeed.IEX, FROM, TO))
                .thenReturn(List.of(bar(FROM, "187.32")));

        mvc.perform(get("/api/marketdata/bars")
                        .param("symbol", "AAPL")
                        .param("timeframe", "M1")
                        .param("from", FROM.toString())
                        .param("to", TO.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].close").value(187.32))
                .andExpect(jsonPath("$[0].symbol").doesNotExist());
    }

    @Test
    void anInvalidSymbolIsA400() throws Exception {
        mvc.perform(get("/api/marketdata/bars")
                        .param("symbol", "NOT A TICKER")
                        .param("timeframe", "M1")
                        .param("from", FROM.toString())
                        .param("to", TO.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"));
    }
}