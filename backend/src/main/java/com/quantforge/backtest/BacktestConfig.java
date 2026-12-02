package com.quantforge.backtest;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Assumptions a backtest makes about trading costs and position sizing.
 *
 * <p>Costs are what separate a backtest that looks good from one that is honest. A strategy
 * that trades often can be profitable before costs and a steady loser after them, so costs are
 * explicit, required inputs rather than an afterthought.
 *
 * @param initialCash        starting cash, in account currency
 * @param slippageBps        adverse price move per fill, in basis points (1 bp = 0.01%): buys fill
 *                           above the open, sells below. Models spread and market impact.
 * @param feeBps             proportional fee per fill, in basis points of the notional value
 * @param commissionPerOrder fixed fee per fill, in account currency (0 for Alpaca equities)
 * @param allocation         fraction of available cash to invest on each entry, in (0, 1]
 */
public record BacktestConfig(
        BigDecimal initialCash,
        BigDecimal slippageBps,
        BigDecimal feeBps,
        BigDecimal commissionPerOrder,
        BigDecimal allocation) {

    public BacktestConfig {
        Objects.requireNonNull(initialCash, "initialCash");
        Objects.requireNonNull(slippageBps, "slippageBps");
        Objects.requireNonNull(feeBps, "feeBps");
        Objects.requireNonNull(commissionPerOrder, "commissionPerOrder");
        Objects.requireNonNull(allocation, "allocation");
        if (initialCash.signum() <= 0) {
            throw new IllegalArgumentException("initialCash must be positive, got " + initialCash);
        }
        requireBpsInRange(slippageBps, "slippageBps");
        requireBpsInRange(feeBps, "feeBps");
        if (commissionPerOrder.signum() < 0) {
            throw new IllegalArgumentException("commissionPerOrder must not be negative, got " + commissionPerOrder);
        }
        if (allocation.signum() <= 0 || allocation.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("allocation must be in (0, 1], got " + allocation);
        }
    }

    /**
     * Sensible defaults: $10,000, 5 bp slippage (a realistic spread for liquid US large caps),
     * 1 bp regulatory-style fee, no commission (Alpaca equities), all-in allocation.
     */
    public static BacktestConfig defaults() {
        return new BacktestConfig(new BigDecimal("10000.00"), new BigDecimal("5"), new BigDecimal("1"),
                BigDecimal.ZERO, BigDecimal.ONE);
    }

    private static void requireBpsInRange(BigDecimal bps, String name) {
        if (bps.signum() < 0 || bps.compareTo(BigDecimal.valueOf(1_000)) > 0) {
            throw new IllegalArgumentException(name + " must be between 0 and 1000 bp (10%), got " + bps);
        }
    }
}