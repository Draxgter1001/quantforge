-- Extensions are part of the schema, so they are versioned like everything else.
-- IF NOT EXISTS: the Timescale Docker image may already have created it in this database.
CREATE EXTENSION IF NOT EXISTS timescaledb;
