package com.quantforge.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SymbolTest {

    // Parameterized tests: one rule, many inputs, each reported as its own test case.
    @ParameterizedTest
    @ValueSource(strings = {"AAPL", "BRK.B", "X", "SPY"})
    void acceptsValidTickers(String raw) {
        assertThat(new Symbol(raw).value()).isEqualTo(raw);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "aapl", "1ABC", "AAPL ", "TOO_LONG_SYMBOL_X", "A-B"})
    void rejectsInvalidTickers(String raw) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Symbol(raw));
    }

    @ParameterizedTest
    @ValueSource(strings = {"aapl", " AAPL ", "Aapl"})
    void factoryNormalisesUserInput(String raw) {
        assertThat(Symbol.of(raw)).isEqualTo(new Symbol("AAPL"));
    }
}
