package com.quantforge.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Application-wide translation of exceptions into HTTP error responses.
 *
 * <p>Responses use <b>Problem Details (RFC 9457)</b>, {@code application/problem+json}:
 * a standard shape ({@code type, title, status, detail}) that clients parse uniformly,
 * instead of each endpoint inventing its own error JSON. Framework errors (malformed JSON,
 * failed {@code @Valid}, wrong parameter types) get the same format from
 * {@code spring.mvc.problemdetails.enabled=true}.
 *
 * <p>Only cross-cutting cases live here. Each module handles its own exception types in its
 * own advice (see {@code MarketDataExceptionHandler}), so {@code common} never depends on a
 * feature module: dependencies point from features to common, never back.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    /**
     * Domain validation errors. Our domain throws IllegalArgumentException only with messages
     * written for API callers ("from must be before to"), so the message is safe to return.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalidRequest(IllegalArgumentException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setTitle("Invalid request");
        return problem;
    }
}