package com.quantforge.strategy.indicator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.within;

import java.util.Random;
import org.junit.jupiter.api.Test;

class SimpleMovingAverageTest {

    @Test
    void isNotReadyUntilThePeriodIsFilled() {
        var sma = new SimpleMovingAverage(3);
        sma.update(1);
        sma.update(2);

        assertThat(sma.isReady()).isFalse();
        assertThatIllegalStateException().isThrownBy(sma::value).withMessageContaining("1 more");
    }

    @Test
    void averagesTheLastPeriodInputsAsTheWindowSlides() {
        var sma = new SimpleMovingAverage(3);
        for (double v : new double[] {1, 2, 3}) {
            sma.update(v);
        }
        assertThat(sma.value()).isEqualTo(2.0);

        sma.update(10); // window is now 2, 3, 10
        assertThat(sma.value()).isEqualTo(5.0);
    }

    @Test
    void periodOfOneIsTheLatestInput() {
        var sma = new SimpleMovingAverage(1);
        sma.update(42);
        assertThat(sma.value()).isEqualTo(42.0);
    }

    @Test
    void runningSumRecoversExactlyAfterHugeValuesLeaveTheWindow() {
        // Worst case for a running sum: huge values enter and leave, then small ones remain.
        // With magnitudes around 1e12, every add/subtract rounds at the ~1e-4 level, and a
        // naive running sum keeps that garbage forever. The once-per-cycle resync removes it.
        int period = 50;
        var sma = new SimpleMovingAverage(period);
        var random = new Random(42); // fixed seed: random-looking, but reproducible
        for (int i = 0; i < 10 * period; i++) {
            sma.update(1e12 + random.nextDouble());
        }
        for (int i = 0; i < period; i++) {
            sma.update(1.234567);
        }

        assertThat(sma.value()).isCloseTo(1.234567, within(1e-12));
    }

    @Test
    void rejectsInvalidInput() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SimpleMovingAverage(0));
        assertThatIllegalArgumentException().isThrownBy(() -> new SimpleMovingAverage(3).update(Double.NaN));
    }
}