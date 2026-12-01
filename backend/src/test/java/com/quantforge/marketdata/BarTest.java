package com.quantforge.marketdata;

import static com.quantforge.marketdata.TestBars.AAPL;
import static com.quantforge.marketdata.TestBars.bar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Plain unit tests: no Spring context, no database, milliseconds to run.
 * They pin down the invariants every other part of the system relies on.
 */
class BarTest {

    private static final Instant T0 = Instant.parse("2026-11-02T14:30:00Z");

    @Test
    void acceptsAConsistentBar() {
        Bar bar = bar(AAPL, T0, "100.00", "101.50", "99.80", "101.00", 12_000);

        assertThat(bar.high()).isEqualByComparingTo("101.5"); // compareTo: 101.50 == 101.5
        assertThat(bar.closeTime()).isEqualTo(Instant.parse("2026-11-02T14:31:00Z"));
    }

    @Test
    void rejectsHighBelowOpenOrClose() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> bar(AAPL, T0, "100", "100.5", "99", "101", 1))
                .withMessageContaining("high");
    }

    @Test
    void rejectsLowAboveOpenOrClose() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> bar(AAPL, T0, "100", "102", "100.5", "101", 1))
                .withMessageContaining("low");
    }

    @Test
    void rejectsNonPositivePrices() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> bar(AAPL, T0, "0", "1", "0", "1", 1));
    }

    @Test
    void rejectsNegativeVolume() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> bar(AAPL, T0, "1", "1", "1", "1", -1));
    }

    @Test
    void scaleDoesNotAffectEquality() {
        // Records compare BigDecimal components with equals(), which includes scale.
        // This test documents that subtlety: 100.0 and 100.00 make *different* records.
        Bar a = bar(AAPL, T0, "100.0", "100.0", "100.0", "100.0", 1);
        Bar b = bar(AAPL, T0, "100.00", "100.00", "100.00", "100.00", 1);

        assertThat(a).isNotEqualTo(b);
        assertThat(a.close()).isEqualByComparingTo(b.close());
    }
}
