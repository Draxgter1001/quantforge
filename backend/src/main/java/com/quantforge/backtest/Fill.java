package com.quantforge.backtest;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One simulated execution: what was bought or sold, when, at what price, and what it cost.
 * The UI draws fills as buy/sell markers on the price chart.
 *
 * @param time     when the fill happened (the open of the bar after the signal)
 * @param side     buy or sell
 * @param quantity whole shares
 * @param price    execution price per share, slippage included
 * @param notional {@code price × quantity}, rounded to cents
 * @param fee      total fees for this fill (commission + proportional fee), rounded up to cents
 */
public record Fill(Instant time, Side side, long quantity, BigDecimal price, BigDecimal notional, BigDecimal fee) {

    public enum Side {
        BUY,
        SELL
    }
}