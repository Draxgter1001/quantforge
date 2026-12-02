package com.quantforge.strategy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SignalTest {

    /**
     * An exhaustive switch over a sealed type: no {@code default} branch. Add a fourth Signal
     * variant and this method stops compiling until it's handled. The compiler, not a code
     * review, guarantees every signal type is dealt with.
     */
    private static String describe(Signal signal) {
        return switch (signal) {
            case Signal.EnterLong enter -> "BUY: " + enter.reason();
            case Signal.ExitLong exit -> "SELL: " + exit.reason();
            case Signal.Hold hold -> "HOLD";
        };
    }

    @Test
    void everySignalCanBeHandledExhaustively() {
        assertThat(describe(new Signal.EnterLong("cross up"))).isEqualTo("BUY: cross up");
        assertThat(describe(new Signal.ExitLong("cross down"))).isEqualTo("SELL: cross down");
        assertThat(describe(Signal.HOLD)).isEqualTo("HOLD");
    }

    @Test
    void signalsAreValuesComparedByContent() {
        assertThat(new Signal.EnterLong("x")).isEqualTo(new Signal.EnterLong("x"));
        assertThat(new Signal.Hold()).isEqualTo(Signal.HOLD);
    }
}