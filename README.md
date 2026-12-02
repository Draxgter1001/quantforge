# QuantForge

Build a trading strategy, backtest it on historical data, run it on a paper-trading account, and track how it performs, all in one app.

**Stack:** Java 25 · Spring Boot 4.2 · PostgreSQL 18 + TimescaleDB · React + TypeScript + Tailwind (coming) · Docker · GitHub Actions

## Quick start

```bash
cp .env.example .env              # set POSTGRES_PASSWORD
docker compose up -d              # TimescaleDB on localhost:5432
cd backend
./mvnw verify                     # unit + integration tests (needs Docker)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
curl localhost:8080/actuator/health
```

## Project layout

```text
backend/    Spring Boot modular monolith (com.quantforge.<module>)
frontend/   React SPA (Phase 1, step 6)
docs/learning/   design notes and the concepts behind each increment
```

## Status

- [x] Foundation: build, config, schema, idempotent bar store
- [x] Alpaca market data client + resumable backfill
- [x] Strategy core: signals, SMA crossover, verified module boundaries
- [ ] Backtest engine and metrics
- [ ] Backtest API and results UI