package com.quantforge.alpaca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import org.junit.jupiter.api.Test;

class AlpacaPropertiesTest {

    private static final URI PAPER = URI.create("https://paper-api.alpaca.markets");
    private static final URI LIVE = URI.create("https://api.alpaca.markets");
    private static final URI DATA = URI.create("https://data.alpaca.markets");
    private static final AlpacaProperties.RateLimit LIMIT = new AlpacaProperties.RateLimit(180, 10);

    @Test
    void paperTradingNeedsNoOptIn() {
        assertThat(new AlpacaProperties("key", "secret", PAPER, DATA, false, LIMIT).tradingUrl()).isEqualTo(PAPER);
    }

    @Test
    void liveTradingIsRefusedWithoutExplicitOptIn() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlpacaProperties("key", "secret", LIVE, DATA, false, LIMIT))
                .withMessageContaining("LIVE");
    }

    @Test
    void liveTradingIsAllowedWithOptIn() {
        assertThat(new AlpacaProperties("key", "secret", LIVE, DATA, true, LIMIT).allowLive()).isTrue();
    }

    @Test
    void toStringNeverContainsTheSecret() {
        String text = new AlpacaProperties("key", "super-secret", PAPER, DATA, false, LIMIT).toString();

        assertThat(text).doesNotContain("super-secret").contains("****");
    }

    @Test
    void credentialsAreOptionalForBacktesting() {
        assertThat(new AlpacaProperties("", "", PAPER, DATA, false, LIMIT).hasCredentials()).isFalse();
    }
}