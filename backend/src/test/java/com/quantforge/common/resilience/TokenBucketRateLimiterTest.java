package com.quantforge.common.resilience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Tests run against a <b>fake clock</b>: "sleeping" just advances a counter. Minutes of
 * simulated traffic take microseconds, and results never depend on how busy the CI machine is.
 */
class TokenBucketRateLimiterTest {

    private static final long ONE_SECOND = Duration.ofSeconds(1).toNanos();

    /** Fake time: sleeping advances the clock instantly and records the total waited. */
    private long now = 0;
    private long totalSlept = 0;

    private TokenBucketRateLimiter limiter(int permitsPerMinute, int burst) {
        return new TokenBucketRateLimiter(permitsPerMinute, Duration.ofMinutes(1), burst,
                () -> now,
                nanos -> {
                    now += nanos;
                    totalSlept += nanos;
                });
    }

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted(); // don't leak an interrupt into the next test
    }

    @Test
    void aFullBucketLetsABurstThroughWithoutWaiting() {
        var limiter = limiter(60, 5);

        for (int i = 0; i < 5; i++) {
            limiter.acquire();
        }

        assertThat(totalSlept).isZero();
    }

    @Test
    void onceEmptyCallersWaitForTheRefillRate() {
        var limiter = limiter(60, 5); // 60/min = one token per second
        for (int i = 0; i < 5; i++) {
            limiter.acquire();
        }

        limiter.acquire(); // the 6th call must wait for one token to refill

        assertThat(totalSlept).isEqualTo(ONE_SECOND);
    }

    @Test
    void neverExceedsBurstPlusRateInAnyOneMinuteWindow() {
        var limiter = limiter(180, 10);

        int callsInFirstMinute = 0;
        while (true) {
            limiter.acquire();
            if (now > Duration.ofMinutes(1).toNanos()) {
                break;
            }
            callsInFirstMinute++;
        }

        // The guarantee the Alpaca configuration relies on: 180 + 10 = 190 < 200.
        assertThat(callsInFirstMinute).isLessThanOrEqualTo(190);
    }

    @Test
    void idleTimeRefillsTheBucketButNeverBeyondItsCapacity() {
        var limiter = limiter(60, 5);
        for (int i = 0; i < 5; i++) {
            limiter.acquire();
        }

        now += Duration.ofHours(1).toNanos(); // idle for an hour: refills to 5, not 3600
        for (int i = 0; i < 5; i++) {
            limiter.acquire();
        }
        assertThat(totalSlept).isZero();

        limiter.acquire();
        assertThat(totalSlept).isEqualTo(ONE_SECOND);
    }

    @Test
    void interruptionIsPropagatedNotSwallowed() {
        var limiter = new TokenBucketRateLimiter(1, Duration.ofMinutes(1), 1, () -> 0L,
                nanos -> {
                    throw new InterruptedException();
                });
        limiter.acquire(); // uses the single token

        assertThatThrownBy(limiter::acquire).isInstanceOf(CancellationException.class);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }
}