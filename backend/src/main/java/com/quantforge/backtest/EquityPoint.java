package com.quantforge.backtest;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Account value at one point in time: cash plus open positions marked at the bar's close.
 * The sequence of these points is the equity curve, the most important chart of a backtest.
 */
public record EquityPoint(Instant time, BigDecimal equity) {
}