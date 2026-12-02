package com.quantforge.backtest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Cash and position accounting for a long-only, single-instrument backtest.
 *
 * <p>Kept separate from the broker (which decides <i>prices</i>) and the engine (which decides
 * <i>when</i>): each class has one reason to change (Single Responsibility Principle).
 * Shorting, multiple instruments or margin would change only this class.
 *
 * <p>Invariants: cash never goes negative, and the account is either flat (quantity 0, no
 * entry) or long (quantity &gt; 0, with an entry fill). Violations throw, because they can
 * only mean an engine bug.
 */
final class Portfolio {

    private BigDecimal cash;
    private long quantity;
    private Fill entry;

    Portfolio(BigDecimal initialCash) {
        this.cash = initialCash;
    }

    boolean isLong() {
        return quantity > 0;
    }

    BigDecimal cash() {
        return cash;
    }

    long quantity() {
        return quantity;
    }

    /**
     * Applies a fill to cash and position.
     *
     * @return the completed trade when the fill closes a position
     */
    Optional<Trade> apply(Fill fill) {
        return switch (fill.side()) {
            case BUY -> {
                if (isLong()) {
                    throw new IllegalStateException("already long; this model holds one position at a time");
                }
                BigDecimal newCash = cash.subtract(fill.notional()).subtract(fill.fee());
                if (newCash.signum() < 0) {
                    throw new IllegalStateException("fill would make cash negative: " + newCash);
                }
                cash = newCash;
                quantity = fill.quantity();
                entry = fill;
                yield Optional.empty();
            }
            case SELL -> {
                if (!isLong() || fill.quantity() != quantity) {
                    throw new IllegalStateException("sell of %d shares does not match position of %d"
                            .formatted(fill.quantity(), quantity));
                }
                cash = cash.add(fill.notional()).subtract(fill.fee());
                BigDecimal fees = entry.fee().add(fill.fee());
                BigDecimal netPnl = fill.notional().subtract(entry.notional()).subtract(fees);
                Trade trade = new Trade(entry.time(), entry.price(), fill.time(), fill.price(), quantity,
                        entry.notional(), fill.notional(), fees, netPnl);
                quantity = 0;
                entry = null;
                yield Optional.of(trade);
            }
        };
    }

    /** Mark-to-market value: cash plus the position valued at {@code markPrice}, in cents. */
    BigDecimal equity(BigDecimal markPrice) {
        return cash.add(markPrice.multiply(BigDecimal.valueOf(quantity)))
                .setScale(SimulatedBroker.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }
}