# 02 · Market data ingestion: Alpaca client, rate limiting, resumable backfill

**Increment goal:** download historical bars from Alpaca into TimescaleDB reliably. That means respecting the provider's limits, surviving its failures, and resuming after a crash. Exposed through two endpoints.

```text
POST /api/marketdata/backfill   {symbol, timeframe, feed?, from, to}  -> pages + bars stored
GET  /api/marketdata/bars?symbol=AAPL&timeframe=M1&from=…&to=…        -> stored series
```

| Layer | Class | Role |
|---|---|---|
| Inbound adapter | `marketdata/web/MarketDataController` | HTTP ↔ use cases |
| Application service | `marketdata/BarBackfillService` | orchestrates fetch → filter → store |
| Ports | `HistoricalBarSource`, `BarRepository` | what the service needs, as interfaces |
| Outbound adapter | `alpaca/internal/AlpacaHistoricalBarSource` | Alpaca implementation of the source port |
| Infrastructure | `common/resilience/TokenBucketRateLimiter`, Spring `RetryTemplate` | resilience mechanisms |

Try it (with your paper keys in `.env`):

```bash
curl -X POST localhost:8080/api/marketdata/backfill -H 'Content-Type: application/json' \
  -d '{"symbol":"AAPL","timeframe":"D1","from":"2025-01-01T00:00:00Z","to":"2026-01-01T00:00:00Z"}'
curl 'localhost:8080/api/marketdata/bars?symbol=AAPL&timeframe=D1&from=2025-01-01T00:00:00Z&to=2025-02-01T00:00:00Z'
```

---

## 1. Hexagonal architecture, now with both sides

Increment 1 had one port (`BarRepository`). Now the shape is complete:

```text
HTTP ──▶ Controller ──▶ BarBackfillService ──▶ HistoricalBarSource ◀── AlpacaHistoricalBarSource ──▶ Alpaca
 (inbound adapter)     (application core)  └─▶ BarRepository       ◀── JdbcBarRepository        ──▶ PostgreSQL
                                                 (ports)               (outbound adapters)
```

- **Dependencies point inwards.** `alpaca` depends on `marketdata` (it implements `marketdata`'s port); `marketdata` knows nothing about Alpaca. Adding Polygon or Binance means a new adapter and no changes to the core.
- **The port is owned by its consumer.** `HistoricalBarSource` lives in `marketdata` because that module defines what it needs. Defining it in `alpaca` would invert the dependency back.
- **Payoff in testing.** `BarBackfillServiceTest` runs the real service against a fake repository and a scripted source: no HTTP, no SQL, milliseconds.

## 2. Declarative HTTP clients

`AlpacaDataApi` is an interface; Spring generates a **dynamic proxy** that turns each call into an HTTP request. It's the same idea as Spring Data repositories, applied to REST.

- The interface mirrors the vendor API exactly (strings, snake_case), so it can be checked against the vendor's docs line by line. Translation happens elsewhere.
- **Composition root.** `AlpacaClientConfiguration` builds everything (RestClient, timeouts, headers, limiter, retry) and exports one bean typed as the port. The limiter and retry template are not beans, so nothing else can accidentally share Alpaca's budget.
- **Alternative considered:** Boot 4's `@ImportHttpServices` with `spring.http.serviceclient.*` properties is more declarative. Building it by hand keeps auth, timeouts and resilience visible in one class, which is better for learning and for one client. With five clients, the declarative registry wins.
- **Timeouts are mandatory.** The JDK default is to wait forever. A connect timeout covers TCP and TLS setup; a read timeout covers waiting for the response. Without them, one hung socket silently stalls a job forever.

## 3. Anti-corruption layer and tolerant reader

- `AlpacaBarsResponse` mirrors Alpaca's JSON (`t`, `o`, `h`…). It never leaves the `alpaca` module; the adapter converts it to `Bar`. If the vendor's model changes, the blast radius is one package. This is DDD's **anti-corruption layer**.
- `@JsonIgnoreProperties(ignoreUnknown = true)` is the **tolerant reader** (Postel's law: *be liberal in what you accept*). Fields we don't use, or that Alpaca adds later, can't break deserialisation.
- **External data is validated like user input.** `toDomain` runs every bar through `Bar`'s invariants. A corrupt bar fails the import loudly instead of silently skewing every future backtest.
- **Contract mismatch handled at the edge.** Alpaca's `end` is *inclusive*; our ranges are half-open. The adapter drops a bar starting exactly at `to`, so the rest of the system never sees the difference.

## 4. Failure classification and retry

Not all failures are equal:

| Failure | Example | Retry? | Why |
|---|---|---|---|
| Transient | timeout, connection reset, 429, 5xx | yes, with backoff | likely to succeed later |
| Permanent | 400, 401, 403, 422 | **no** | the request itself is wrong; retrying burns quota and delays the real error |

- The classification happens in **one place** (`requestPage`), producing two exception types. The retry policy is then just `includes(TransientMarketDataException.class)`.
- **Exponential backoff** (0.5s, 1s, 2s, 4s, capped) gives a struggling server room to recover. **Jitter** spreads clients out, so failures that happened together don't retry together and cause a *thundering herd*.
- **Retry budget.** After 4 retries we give up and surface the error (HTTP 503). Infinite retries hide outages and pile up work.
- **Only idempotent operations are safely retryable.** A GET can be repeated freely. A POST that places an order can't: after a timeout you don't know whether it executed. That needs *idempotency keys* (Alpaca's `client_order_id`), coming in the trading phase.
- **Spring Framework 7** ships `RetryTemplate` / `@Retryable` in core; the separate Spring Retry project is superseded.

## 5. Rate limiting with a token bucket

- **Algorithm.** A bucket holds up to `burst` tokens and refills at `rate`. Each call takes a token or waits. It allows short bursts and enforces the average rate.
- **The sizing trap.** In any window of length *T*, up to `burst + rate·T` calls can pass. With Alpaca's 200/min limit, a "rate 180/min, burst 180" bucket allows **360** calls in a minute. We use 180/min with a burst of 10: at most 190. `neverExceedsBurstPlusRateInAnyOneMinuteWindow` proves it.
- **Client-side vs server-side.** Alpaca enforces its limit regardless; ours avoids hitting it (429s and retries cost time). Retries also take permits, so recovery traffic is limited too.
- **Concurrency design.** Hold the lock only for arithmetic; *reserve* the token (the balance may go negative, forming a queue); sleep **outside** the lock. Sleeping inside a `synchronized` block would make every thread wait behind the sleeper.
- **Interrupts.** Never swallow `InterruptedException`. Restore the flag (`Thread.currentThread().interrupt()`) and stop, so executors and shutdown hooks can cancel work.
- **Alternatives:** Resilience4j `RateLimiter` or Bucket4j. We wrote our own because the algorithm is small, interview-relevant and fully testable. Behind the `RateLimiter` interface it can be swapped in one line.

## 6. Testing time-dependent code

`Instant.now()` and `Thread.sleep()` inside logic make tests slow and flaky. Instead **time is a dependency**:

- `Clock` is injected into `BarBackfillService`; tests use `Clock.fixed(...)`.
- `TokenBucketRateLimiter` takes a `nanoTime` supplier and a `Sleeper`; tests advance a counter. A minute of traffic is simulated in microseconds, deterministically.

## 7. Resumable, idempotent ingestion

- **Transaction per page, not per job.** If page 7 of 12 fails, pages 1–6 stay committed. One giant transaction would lose everything and hold locks and memory for the whole download.
- **High-water mark.** `catchUp` starts after the newest stored bar (`latestOpenTime + 1 bar`), so a crashed job resumes where it stopped. Combined with idempotent upserts, running it twice is harmless. That is the basis of *at-least-once* processing done safely.
- **Bounded work units.** Long gaps are split into windows of at most 366 days. Every request stays predictable in duration and quota, whatever the gap.
- **Never store the forming bar.** At 15:00:30 the 15:00 bar is incomplete. Storing it would let a backtest see a close price that never existed, a subtle form of **look-ahead bias**.

## 8. Split-adjusted prices

When a stock splits 4:1, its raw price drops 75% overnight. A strategy reading raw bars sees a crash that never happened. `adjustment=split` rescales history so the series is continuous.

The trade-off: adjusted history changes whenever a *new* split happens, and `catchUp` only fetches new bars. A future improvement is to re-backfill a symbol after a corporate action; our upsert already overwrites the changed values.

## 9. REST API design

- **DTOs at the edge.** `BackfillRequest`/`BarResponse` define the JSON contract; domain types stay free of JSON concerns and can change without breaking clients.
- **Two validation layers.** Bean Validation reports *all* malformed fields at once; domain constructors enforce the rules for every caller, HTTP or not. `@AssertTrue` handles cross-field rules.
- **Problem Details (RFC 9457).** One error format for everything: our handlers, plus framework errors through `spring.mvc.problemdetails.enabled`.
- **Status codes carry meaning.** 400 = your request is wrong; 502 = upstream rejected it; 503 = upstream temporarily down, retry later; 500 = our bug.
- **Module-owned error handling.** `common` handles only generic errors; `marketdata` maps its own exceptions. `common` never depends on a feature module.
- **Synchronous by design, for now.** The backfill call blocks, bounded by the range cap. Long-running work should return `202 Accepted` plus a job URL to poll; we'll do that when ingestion moves to a scheduler.

## 10. Test doubles: fakes, stubs and mocks

| Double | Here | Use it when |
|---|---|---|
| **Fake** (working, simplified implementation) | `InMemoryBarRepository` | ports you own; tests assert *outcomes* |
| **Stub** (canned answers) | `ScriptedSource`, lambda `AlpacaDataApi` | you need to drive a scenario |
| **Mock** (verifies interactions) | `@MockitoBean` in `MarketDataControllerTest` | the interaction *is* the contract under test |

Over-mocking couples tests to implementation details: every refactor breaks tests that never caught a bug. Prefer fakes and stubs; mock at boundaries.

**Slice tests** (`@WebMvcTest`) start only the web layer: routing, JSON, validation and error mapping, without a database. They sit between unit and full integration tests in the pyramid.

---

## Revision questions

1. Why is `HistoricalBarSource` defined in `marketdata` and not in `alpaca`? What would break if it moved?
2. A colleague configures the bucket as 200/min with a burst of 200 to "match Alpaca's limit". What's the worst case in one minute, and what happens?
3. Which HTTP failures should be retried, which not, and why does the HTTP method matter?
4. What problem does jitter solve that exponential backoff alone does not?
5. Why does the limiter sleep *outside* the synchronized block? What would happen with 50 threads otherwise?
6. Explain how per-page transactions, a high-water mark and idempotent upserts together make ingestion crash-safe.
7. Why is storing the currently forming bar a form of look-ahead bias?
8. What is an anti-corruption layer, and which classes form it here?
9. When is a mock the right test double, and when does it make tests worse?
10. 502 vs 503 vs 500: what does each tell the client, and which should trigger an automatic retry?

**Next increment:** the strategy core: `Signal`, `Strategy`, the SMA crossover with ta4j, and Spring Modulith verifying module boundaries.