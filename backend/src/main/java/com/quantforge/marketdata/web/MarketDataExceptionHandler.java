package com.quantforge.marketdata.web;

import com.quantforge.marketdata.MarketDataException;
import com.quantforge.marketdata.TransientMarketDataException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps market data provider failures to HTTP responses. The status code tells the client
 * whose fault it is, and whether retrying makes sense:
 * <ul>
 *   <li><b>503 Service Unavailable:</b> transient upstream failure (we already retried with
 *       backoff); trying again later may well succeed.</li>
 *   <li><b>502 Bad Gateway:</b> the upstream rejected the request or sent bad data; we act as
 *       a gateway to it, and repeating the request won't help.</li>
 * </ul>
 * Neither is a 500, which means "a bug in our code".
 */
@RestControllerAdvice
class MarketDataExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(MarketDataExceptionHandler.class);

    @ExceptionHandler(TransientMarketDataException.class)
    ProblemDetail unavailable(TransientMarketDataException e) {
        log.warn("Market data provider unavailable after retries: {}", e.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The market data provider is temporarily unavailable. Try again shortly.");
        problem.setTitle("Market data provider unavailable");
        return problem;
    }

    @ExceptionHandler(MarketDataException.class)
    ProblemDetail failed(MarketDataException e) {
        // The upstream's raw message may contain internals: log it in full, return a generic detail.
        log.error("Market data provider request failed", e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "The market data provider rejected the request or returned invalid data.");
        problem.setTitle("Market data provider error");
        return problem;
    }
}