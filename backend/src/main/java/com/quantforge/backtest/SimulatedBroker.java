package com.quantforge.backtest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;

/**
 * The fill model: turns "buy/sell at this bar's open" into a concrete execution, applying
 * slippage, fees and position sizing.
 *
 * <p><b>Rounding policy: always against ourselves.</b> Buy prices round up, sell prices round
 * down, fees round up to the next cent. Each rounding is tiny, but over thousands of fills a
 * model that rounds in its own favour inflates results. A conservative backtest that
 * underestimates is far less dangerous than one that overestimates.
 *
 * <p><b>BigDecimal hygiene:</b> every operation that can produce more digits states its scale
 * and rounding mode explicitly. Basis points become fractions with {@code movePointLeft(4)},
 * which is exact, never with {@code divide}, which throws for non-terminating results such as 1/3.
 */
final class SimulatedBroker {

    static final int PRICE_SCALE = 4;
    static final int MONEY_SCALE = 2;

    private final BigDecimal slippage;    // as a fraction, e.g. 0.0005 for 5 bp
    private final BigDecimal feeRate;     // as a fraction
    private final BigDecimal commission;
    private final BigDecimal allocation;

    SimulatedBroker(BacktestConfig config) {
        this.slippage = config.slippageBps().movePointLeft(4);
        this.feeRate = config.feeBps().movePointLeft(4);
        this.commission = config.commissionPerOrder();
        this.allocation = config.allocation();
    }

    /**
     * Buys as many whole shares as {@code allocation × cash} affords, fees included.
     *
     * @return empty if not even one share is affordable (the order is rejected)
     */
    Optional<Fill> buy(Instant time, BigDecimal open, BigDecimal cash) {
        BigDecimal price = open.multiply(BigDecimal.ONE.add(slippage)).setScale(PRICE_SCALE, RoundingMode.CEILING);
        BigDecimal budget = cash.multiply(allocation).subtract(commission);
        if (budget.signum() <= 0) {
            return Optional.empty();
        }
        // First estimate: budget / (price incl. proportional fee), rounded down to whole shares.
        BigDecimal costPerShare = price.multiply(BigDecimal.ONE.add(feeRate));
        long quantity = budget.divide(costPerShare, 0, RoundingMode.FLOOR).longValueExact();
        // Cent rounding of notional and fee can push the exact cost over the cash we have.
        while (quantity > 0 && totalCost(price, quantity).compareTo(cash) > 0) {
            quantity--;
        }
        if (quantity == 0) {
            return Optional.empty();
        }
        BigDecimal notional = notional(price, quantity);
        return Optional.of(new Fill(time, Fill.Side.BUY, quantity, price, notional, fee(notional)));
    }

    /** Sells the whole position. A market sell always fills in this model. */
    Fill sell(Instant time, BigDecimal open, long quantity) {
        BigDecimal price = open.multiply(BigDecimal.ONE.subtract(slippage)).setScale(PRICE_SCALE, RoundingMode.FLOOR);
        BigDecimal notional = notional(price, quantity);
        return new Fill(time, Fill.Side.SELL, quantity, price, notional, fee(notional));
    }

    private BigDecimal totalCost(BigDecimal price, long quantity) {
        BigDecimal notional = notional(price, quantity);
        return notional.add(fee(notional));
    }

    /** Cash changes hands in cents; HALF_EVEN ("banker's rounding") avoids a systematic bias. */
    private static BigDecimal notional(BigDecimal price, long quantity) {
        return price.multiply(BigDecimal.valueOf(quantity)).setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    private BigDecimal fee(BigDecimal notional) {
        return commission.add(notional.multiply(feeRate)).setScale(MONEY_SCALE, RoundingMode.CEILING);
    }
}