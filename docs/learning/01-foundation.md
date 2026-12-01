# 01 · Foundation: build, configuration, schema, bar store

**Increment goal:** a backend that starts against a real TimescaleDB, applies its schema with Flyway, and can store and query price bars idempotently. Every later feature (Alpaca ingestion, backtesting, live trading) reads or writes through this foundation.

| What | Where |
|---|---|
| Build and dependencies | `backend/pom.xml`, `backend/mvnw` |
| Configuration | `application.yml`, `application-dev.yml`, `alpaca/AlpacaProperties.java` |
| Schema | `db/migration/V1__…`, `V2__…` |
| Domain values | `marketdata/Symbol`, `Timeframe`, `DataFeed`, `Bar` |
| Persistence | `marketdata/BarRepository` (port), `marketdata/internal/JdbcBarRepository` (adapter) |
| Tests | `*Test` (unit), `*IT` (integration, Testcontainers) |

Run it:

```bash
cp .env.example .env && docker compose up -d
cd backend
./mvnw test        # unit tests only, no Docker, seconds
./mvnw verify      # + integration tests against TimescaleDB in Docker
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

---

## 1. Dependency management

**Parent POM and BOM.** `spring-boot-starter-parent` imports a *bill of materials*: a curated list of library versions tested together. That's why our dependencies have no `<version>`. Picking versions yourself means re-solving compatibility (Hibernate vs Spring Data vs the JDBC driver) on every upgrade. With a BOM, upgrading is a one-line change to the parent version.

**Scopes say who can see a dependency:**

- `compile` (default): needed to compile and run.
- `runtime`: needed to run, but our code must never import it. The PostgreSQL driver is `runtime` because we only code against `java.sql`/Spring JDBC interfaces. If someone imports `org.postgresql.*` by accident, compilation fails: the scope enforces the abstraction.
- `test`: on the test classpath only.
- `optional`: not passed on to projects that depend on this one (devtools).

**Annotation processors and JDK 23+.** javac stopped running processors it finds on the classpath by default. That is a security and reproducibility fix: a dependency could otherwise silently run code at compile time. So the configuration processor is declared explicitly in `annotationProcessorPaths`.

**The Maven Wrapper** pins the Maven version in `.mvn/wrapper/maven-wrapper.properties`, so "works on my machine" can't come from a different build tool version.

## 2. Two kinds of tests, two phases

Surefire runs `*Test` in `mvn test`; Failsafe runs `*IT` in `mvn verify`. This puts the **test pyramid** into the build:

- **Unit tests** (many): pure Java, milliseconds, no I/O. They check domain rules. You run them constantly.
- **Integration tests** (fewer): real database, seconds. They check that SQL, migrations and wiring actually work.

Keeping them apart keeps the inner loop fast without giving up realism before merge.

## 3. Configuration as code, secrets outside it

From the [Twelve-Factor App](https://12factor.net/config): config that varies between environments comes from the environment, never from code. `application.yml` holds placeholders (`${POSTGRES_PASSWORD}`); real values come from environment variables or the git-ignored `.env`.

`AlpacaProperties` shows three patterns:

- **Fail fast.** A typed, validated `@ConfigurationProperties` record breaks startup on bad config, instead of failing hours later on the first API call. The earliest possible failure is the cheapest one.
- **Mistake-proofing (poka-yoke).** The compact constructor refuses a live-trading URL unless `allow-live=true`. Make the dangerous action require a deliberate, separate step.
- **Secret hygiene.** A record's generated `toString()` prints every field, so the secret would end up in logs. The override redacts it. Logs are often shipped to third-party systems, which makes leaked secrets in logs a real and common incident.

## 4. Schema evolution with migrations

Flyway applies `V<n>__*.sql` files in order and records each in `flyway_schema_history` with a checksum.

- **Never edit an applied migration.** Other databases (CI, a teammate's laptop, production) already ran the old version. Editing it makes environments diverge, and Flyway refuses to start because of the checksum mismatch. Fix forward with `V3__…`.
- **Expand/contract** is how you change a schema without downtime. Example: crypto needs fractional volume, but `price_bar.volume` is `bigint`. (1) *Expand*: add a new `numeric` column and write both. (2) Migrate readers and backfill. (3) *Contract*: drop the old column. Each step is safe while old and new code run side by side.
- **Identity gaps are normal.** `INSERT … ON CONFLICT DO NOTHING` still uses up a sequence value. Never assume IDs are contiguous or meaningful.

## 5. Modelling time-series data

- **Natural key `(instrument_id, timeframe, feed, ts)`.** A bar *is* "this instrument, this period, this feed, this time". Using that as the primary key makes duplicates impossible and gives idempotent upserts for free. A surrogate `id` would allow duplicate bars unless you also added this unique constraint.
- **Hypertable.** Timescale partitions by `ts` into 7-day chunks. A query for one week scans one chunk, not the whole table (*chunk exclusion*). Old chunks can be compressed or dropped as a unit, which is far cheaper than `DELETE`.
- **Why the key must include `ts`.** Uniqueness is enforced *per chunk*. A unique key without the partition column would need a cross-chunk check, which Timescale doesn't do.
- **`text` + `CHECK` over `ENUM`.** PostgreSQL enum values can't be removed and are awkward to change inside migrations. A CHECK constraint is a one-line change.
- **`numeric(20,8)` over `double precision`.** Binary floating point can't represent 0.1 exactly, so prices drift by tiny amounts and equality checks fail.
- **`timestamptz` over `timestamp`.** `timestamptz` stores an absolute instant; `timestamp` stores a wall-clock reading with no zone, which becomes ambiguous during DST changes.

## 6. Value objects and invariants

`Symbol` and `Bar` are **value objects**: immutable, compared by value, and *valid by construction*. The compact constructor runs on every construction path, so it is impossible to hold an invalid `Bar`.

- **Primitive obsession** is passing `String symbol, String timeframe` everywhere. Every method must re-validate, and arguments can be swapped silently. Types make wrong calls fail to compile.
- **`BigDecimal.equals` vs `compareTo`.** `equals` compares scale (`1.0 ≠ 1.00`); `compareTo` compares value. Records use `equals` for components, so `BarTest.scaleDoesNotAffectEquality` pins that subtlety down.
- **Defence in depth.** The database `CHECK` constraints repeat the domain rules. The domain protects normal code paths; the database protects against raw SQL, bugs, other writers and future code.

## 7. Ports, adapters and dependency direction

`BarRepository` (interface, in the module's public package) is the **port**. `JdbcBarRepository` (package-private, in `internal`) is the **adapter**.

- **Dependency Inversion Principle.** The backtester will depend on the abstraction, not on SQL. You can test it with an in-memory fake and swap storage without touching it.
- **Encapsulation at module level.** A package-private class in `internal` is invisible to other modules, so the public API stays small and deliberate. Spring Modulith will later *verify* this boundary in a test.
- **Constructor injection.** Dependencies are `final`, visible in the signature, and the class can be built in a plain unit test with `new`. Field injection hides dependencies and needs reflection.

## 8. Idempotency, upserts and batching

**Idempotent operations** give the same result whether they run once or many times. Network calls fail, jobs crash, and messages get redelivered, so anything that can be retried must be idempotent. `saveAll` gets this from `INSERT … ON CONFLICT DO UPDATE`.

- **`WHERE (…) IS DISTINCT FROM (…)`** skips updates that change nothing. Under **MVCC**, every `UPDATE` writes a new row version and leaves a dead one for VACUUM, even when values are identical. Re-ingesting unchanged history would otherwise churn the table and the WAL. `IS DISTINCT FROM` is the NULL-safe version of `<>`.
- **One transaction per batch (atomicity).** Either all bars land or none do, so readers never see a half-written series.
- **JDBC batching + `reWriteBatchedInserts=true`.** One round trip carries many rows. Network latency, not SQL execution, usually dominates bulk inserts.

## 9. Half-open intervals `[from, to)`

Bars cover `[openTime, closeTime)`, and queries take `[from, to)`. Half-open ranges tile perfectly: `[Mon, Tue) + [Tue, Wed) = [Mon, Wed)`, with no double counting at boundaries and no gaps. This is the same convention as `String.substring`, `List.subList` and Python slices. Closed ranges `[a, b]` force awkward `b - 1ms` arithmetic.

## 10. Testing techniques used

- **Test data builder** (`TestBars`). Tests state only what matters; defaults keep them short, and constructor changes touch one file.
- **Parameterized tests** (`SymbolTest`). One rule, many inputs, each reported separately.
- **Rollback per test** (`@Transactional` on `BarRepositoryIT`). Each test starts clean, so tests are independent and order doesn't matter.
- **Context caching.** Both `*IT` classes share one configuration, so Spring reuses one application context and one container. Changing the configuration per test class (e.g. `@MockitoBean` in one of them) creates a new context and slows the suite.
- **Real database over H2.** `QuantforgeApplicationIT` asserts that `price_bar` is a hypertable, which H2 can't even express.

---

## Revision questions

1. Why is the PostgreSQL driver `runtime` scope, and what mistake does that prevent?
2. A teammate edits `V2__…sql` to fix a typo after it was merged. What breaks, where, and what should they have done?
3. Why must every unique constraint on a hypertable include the time column?
4. `saveAll` is called twice with the same 10,000 bars. How many rows are written the second time, and why does that matter under MVCC?
5. Give two reasons to keep `BarRepository` as an interface when it has only one implementation.
6. Why does `Bar` validate in a compact constructor, not in a separate `validate()` method?
7. What goes wrong if timestamps are stored as `timestamp` (without time zone) and the server's zone changes?
8. Why are `[from, to)` ranges preferred over `[from, to]` for time-series queries?
9. What makes a record's default `toString()` a security risk, and where else might the same leak happen?
10. What is the trade-off of Testcontainers versus H2, and when might H2 still be acceptable?

**Next increment:** the Alpaca market data client (an HTTP Service Client interface), rate limiting, and a resumable backfill job that uses `latestOpenTime`.
