package com.quantforge.common;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Exposes the system clock as a bean.
 *
 * <p>Code that asks "what time is it?" through an injected {@link Clock}, never through
 * {@code Instant.now()} directly, can be tested with {@code Clock.fixed(...)}. Otherwise the
 * outcome of a test would depend on when it runs (flaky tests at midnight, on weekends, ...).
 */
@Configuration(proxyBeanMethods = false)
class TimeConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}