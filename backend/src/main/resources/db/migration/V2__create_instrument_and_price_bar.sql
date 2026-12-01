-- =====================================================================
-- instrument: one row per tradable symbol. A regular (relational) table.
-- =====================================================================
CREATE TABLE instrument (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Upper-case ticker such as AAPL or BRK.B. The database repeats the domain's rule
    -- (defence in depth): even a manual INSERT or a future bug can't store garbage.
    symbol      text        NOT NULL UNIQUE CHECK (symbol ~ '^[A-Z][A-Z0-9.]{0,14}$'),
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- =====================================================================
-- price_bar: OHLCV bars. Becomes a TimescaleDB hypertable below.
-- =====================================================================
CREATE TABLE price_bar (
    instrument_id bigint        NOT NULL REFERENCES instrument (id),
    -- text + CHECK rather than a PostgreSQL ENUM type: adding a value later is a one-line
    -- constraint change, while ENUM values can't be removed and are awkward to migrate.
    timeframe     text          NOT NULL CHECK (timeframe IN ('M1', 'M5', 'M15', 'H1', 'D1')),
    -- Which data feed produced the bar. IEX and SIP volumes differ, so series never mix feeds.
    feed          text          NOT NULL CHECK (feed IN ('IEX', 'SIP')),
    -- Bar OPEN time, always UTC. timestamptz stores an absolute instant, never a wall-clock time.
    ts            timestamptz   NOT NULL,
    -- Exact decimals: prices are money-like and must not suffer binary floating-point error.
    open          numeric(20, 8) NOT NULL,
    high          numeric(20, 8) NOT NULL,
    low           numeric(20, 8) NOT NULL,
    close         numeric(20, 8) NOT NULL,
    -- US equities trade whole shares. Crypto (fractional volume) would need a later migration.
    volume        bigint        NOT NULL CHECK (volume >= 0),

    CONSTRAINT price_bar_ohlc_consistent CHECK (
        low > 0
        AND low  <= LEAST(open, close)
        AND high >= GREATEST(open, close)
    ),

    -- Natural key: a bar is identified by what it measures and when. It makes ingestion
    -- idempotent (ON CONFLICT) and is also the index our range queries use.
    -- TimescaleDB requires every unique constraint to include the time column (ts):
    -- uniqueness is enforced per chunk, so the partitioning column must be part of the key.
    PRIMARY KEY (instrument_id, timeframe, feed, ts)
);

-- Turn price_bar into a hypertable partitioned by ts into 7-day chunks.
-- Queries for a date range only scan the chunks that overlap it ("chunk exclusion"),
-- and old chunks can later be compressed or dropped as whole units.
SELECT create_hypertable('price_bar', by_range('ts', INTERVAL '7 days'));
