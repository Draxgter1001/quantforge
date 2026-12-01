package com.quantforge.marketdata;

/**
 * Where a bar's prices and volume came from.
 *
 * <p>IEX is a single exchange (Alpaca's free real-time feed); SIP is the consolidated feed
 * across all US exchanges. They report different volumes for the same minute, so the feed is
 * part of a bar's identity and series never mix the two.
 */
public enum DataFeed {
    IEX,
    SIP
}
