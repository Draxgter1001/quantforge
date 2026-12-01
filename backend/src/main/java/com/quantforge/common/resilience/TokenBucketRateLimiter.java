package com.quantforge.common.resilience;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.function.LongSupplier;

/**
 * Thread-safe token bucket.
 *
 * <p><b>The algorithm:</b> a bucket holds up to {@code burst} tokens and refills continuously at
 * {@code permits / period}. Each call takes one token; with none left, the caller waits until one
 * has refilled. This allows short bursts while enforcing the long-run average rate.
 *
 * <p><b>Sizing for a provider limit</b> (Alpaca free tier: 200 calls/minute). In any window of
 * length {@code period}, at most {@code burst + permits} calls can pass: a full bucket, plus
 * everything refilled during the window. So 180/minute with a burst of 10 allows at most 190
 * calls in any minute. A burst of 180 would allow 360, breaching the limit even though the
 * "rate" looks right.
 *
 * <p><b>Concurrency design:</b> the lock is held only to do arithmetic. A caller that must wait
 * <i>reserves</i> its token first (the balance may go negative, forming an implicit queue),
 * releases the lock, and then sleeps. Sleeping while holding the lock would serialise every
 * caller behind the sleeper, including ones that could proceed immediately.
 *
 * <p><b>Testability:</b> time is injected ({@code nanoTime}, {@code sleeper}) so tests can run
 * hours of simulated traffic in microseconds, deterministically.
 */
public final class TokenBucketRateLimiter implements RateLimiter {

    /** Sleeps for the given number of nanoseconds. Injected so tests can fake the passage of time. */
    @FunctionalInterface
    public interface Sleeper {
        void sleepNanos(long nanos) throws InterruptedException;
    }

    private final double capacity;
    private final double tokensPerNano;
    private final LongSupplier nanoTime;
    private final Sleeper sleeper;

    // Guarded by "this".
    private double tokens;
    private long lastRefillNanos;

    public TokenBucketRateLimiter(int permits, Duration period, int burst) {
        this(permits, period, burst, System::nanoTime,
                nanos -> Thread.sleep(Duration.ofNanos(nanos)));
    }

    public TokenBucketRateLimiter(int permits, Duration period, int burst,
                                  LongSupplier nanoTime, Sleeper sleeper) {
        if (permits <= 0 || burst <= 0 || period.isZero() || period.isNegative()) {
            throw new IllegalArgumentException("permits, burst and period must be positive");
        }
        this.capacity = burst;
        this.tokensPerNano = (double) permits / period.toNanos();
        this.nanoTime = nanoTime;
        this.sleeper = sleeper;
        this.tokens = burst; // start full: the first calls don't wait
        this.lastRefillNanos = nanoTime.getAsLong();
    }

    @Override
    public void acquire() {
        long waitNanos;
        synchronized (this) {
            refill();
            tokens -= 1; // reserve our token, even if that takes the balance below zero
            waitNanos = tokens >= 0 ? 0 : (long) Math.ceil(-tokens / tokensPerNano);
        }
        if (waitNanos > 0) {
            try {
                sleeper.sleepNanos(waitNanos);
            } catch (InterruptedException e) {
                // Never swallow an interrupt: restore the flag so code further up the stack
                // (e.g. a shutting-down executor) can still see that it was asked to stop.
                Thread.currentThread().interrupt();
                throw new CancellationException("interrupted while waiting for a rate-limit permit");
            }
        }
    }

    private void refill() {
        long now = nanoTime.getAsLong();
        long elapsed = now - lastRefillNanos; // nanoTime differences are safe even across overflow
        if (elapsed > 0) {
            tokens = Math.min(capacity, tokens + elapsed * tokensPerNano);
            lastRefillNanos = now;
        }
    }
}