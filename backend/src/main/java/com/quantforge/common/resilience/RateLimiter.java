package com.quantforge.common.resilience;

/**
 * Limits how often an operation may run. Callers simply call {@link #acquire()} before the
 * operation; how the limit is enforced is the implementation's business.
 *
 * <p>An interface (rather than using the token bucket class directly) lets tests pass a no-op
 * limiter, {@code () -> {}}, so they don't have to wait.
 */
@FunctionalInterface
public interface RateLimiter {

    /** Blocks until one more call is permitted. */
    void acquire();
}