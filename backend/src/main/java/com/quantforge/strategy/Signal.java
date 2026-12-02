package com.quantforge.strategy;

import java.util.Objects;

/**
 * What a strategy wants to do after seeing a bar.
 *
 * <p><b>A sealed interface</b> lists every permitted implementation. The compiler therefore
 * knows the complete set, and a {@code switch} over a {@code Signal} without a {@code default}
 * must handle every case:
 *
 * <pre>{@code
 * switch (signal) {
 *     case Signal.EnterLong e -> openPosition(e.reason());
 *     case Signal.ExitLong x  -> closePosition(x.reason());
 *     case Signal.Hold h      -> { }
 * }
 * }</pre>
 *
 * If a new signal (say {@code EnterShort}) is added later, every such switch stops compiling
 * until it handles the new case. With an {@code if/else instanceof} chain or a {@code default}
 * branch, the new signal would be silently ignored, and in a trading system that means
 * silently wrong behaviour.
 *
 * <p><b>Why not an enum?</b> Each variant can carry its own data: today a human-readable
 * reason (shown in the trade log), later a suggested stop-loss on entries.
 *
 * <p>A strategy only says <i>what</i> it wants. <i>How much</i> to buy (position sizing) and
 * <i>whether</i> it's allowed (risk limits) are decided elsewhere: separation of concerns.
 */
public sealed interface Signal permits Signal.EnterLong, Signal.ExitLong, Signal.Hold {

    /** The single "do nothing" signal. Hold carries no data, so one shared instance is enough. */
    Signal HOLD = new Hold();

    /** Open a long position (buy) if not already in one. */
    record EnterLong(String reason) implements Signal {
        public EnterLong {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Close the long position (sell) if one is open. */
    record ExitLong(String reason) implements Signal {
        public ExitLong {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Do nothing this bar. */
    record Hold() implements Signal {
    }
}