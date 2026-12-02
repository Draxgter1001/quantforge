# 04 · Backtest engine: execution, accounting, metrics

**Increment goal:** replay stored bars through a strategy and a simulated broker, account for every cent, and measure the result honestly.

| Class | Responsibility | Pure? |
|---|---|---|
| `BacktestEngine` | event loop: execute → mark to market → decide | yes |
| `SimulatedBroker` | fill model: slippage, fees, position sizing | yes |
| `Portfolio` | cash and position accounting, trade bookkeeping | yes |
| `MetricsCalculator` | return, CAGR, drawdown, Sharpe, win rate, profit factor | yes |
| `BacktestService` | loads bars from the repository, calls the engine | Spring + DB |
| `BacktestConfig`, `Fill`, `Trade`, `EquityPoint`, `PerformanceMetrics`, `BacktestResult` | immutable values | — |

---

## 1. The event loop and look-ahead bias

For each bar, in this exact order:

1. **Execute** the order decided at the previous close, at *this bar's open*.
2. **Mark to market** at this bar's close → one equity point.
3. **Decide**: give the completed bar to the strategy; its signal becomes the next order.

A signal computed from bar *n*'s close can't trade at bar *n*'s close: by the time the close is known, the bar is over. Filling there is **look-ahead bias**, the most common reason backtests beat reality. `entersAtTheNextBarsOpenNeverAtTheSignalBarsClose` pins it down: the buy fills at 101.00 (next open + slippage), not 106.05 (signal-bar close + slippage).

Edge cases this loop makes explicit:
- A signal on the **last bar** is never filled; there's no next open.
- An entry while long, or an exit while flat, is **ignored and counted**. A high count often reveals a strategy bug.
- An entry that can't afford one share is **rejected and counted**.

## 2. Separation of concerns: engine, broker, portfolio

Three classes, three reasons to change (**Single Responsibility Principle**):

- **When** to trade → engine. Changes if we add limit orders or intrabar stops.
- **At what price and cost** → broker. Changes with a better slippage model (volume-based impact).
- **What we own** → portfolio. Changes for shorting, margin or multiple instruments.

Package-private classes keep the module's API small: other modules see `BacktestEngine`, `BacktestService` and the result types, nothing else.

## 3. Money with BigDecimal, done properly

- **Explicit scale and rounding everywhere.** `setScale(2, HALF_EVEN)` for cash. `divide(x, 0, FLOOR)` for share counts. `MathContext.DECIMAL64` for ratios. An unqualified `BigDecimal.divide` throws `ArithmeticException` on non-terminating results such as 1/3.
- **Basis points via `movePointLeft(4)`**: exact, no division involved.
- **Round against yourself.** Buy prices round *up*, sell prices *down*, fees *up*. One cent per fill is invisible; one cent per fill over 10,000 fills, always in your favour, is a fake edge.
- **Banker's rounding (`HALF_EVEN`)** for neutral amounts such as notional: it rounds .5 to the even neighbour, so errors don't accumulate in one direction.
- **`compareTo`, not `equals`**, in assertions: `isEqualByComparingTo("909.00")`.

## 4. Transaction costs make or break a strategy

The config forces three costs into every backtest: **slippage** (spread and market impact), a **proportional fee** and a **fixed commission**. The golden-master dataset shows why: SMA 10/30 makes 11 round trips, and fees alone are $21.68. On top come slippage on 22 fills and the whipsaw losses.

The headline result: the strategy **loses 9.5%** while buy-and-hold gains **40%**. Trend-following in a choppy market buys late, sells late and pays costs each time. A backtest's most valuable output is often "don't trade this".

## 5. The metrics, and their traps

| Metric | Formula | Trap handled |
|---|---|---|
| Total return | final / initial - 1 | — |
| CAGR | (final/initial)^(1/years) - 1 | `null` under 30 days: annualising a lucky week turns +2% into "+180%/year" |
| Max drawdown | max over t of (running peak - equity) / running peak | single pass, O(n); includes the initial equity as the first peak |
| Sharpe | mean / sample std of **daily** returns × √252, risk-free 0 | daily resampling makes results comparable across bar sizes; `null` with no volatility |
| Win rate | winners / closed trades | `null` with no trades, not 0 |
| Profit factor | gross profit / gross loss | `null` with no losers: division by zero is undefined, not "infinitely good" |
| Exposure | bars held / total bars | shows how much of the period capital was actually at risk |

- **Sample vs population standard deviation.** Returns are a *sample* of the strategy's behaviour, so we divide by n - 1 (Bessel's correction). The test checks against Python's `statistics.stdev`, an independent reference.
- **√252 annualisation** assumes independent daily returns. That's a convention, not a law; serial correlation makes it inaccurate. Know the assumption you're making.
- **Exchange-local days.** Daily returns group by `America/New_York` dates, not UTC. A 20:00 UTC point is 15:00 in New York and belongs to that trading day. Grouping by UTC would split or merge sessions wrongly.
- **`null` over sentinel values.** 0, NaN and ±Infinity all mislead or break JSON. `null` honestly says "undefined here".

## 6. Testing strategy for numerical code

- **Scripted strategy (a stub).** `BacktestEngineTest` drives the engine with predetermined signals, so engine bugs and strategy bugs can't mask each other. Every expected number is derived in a comment.
- **Pure functions, known answers.** Each metric is tested on tiny inputs: a drawdown you can see, a Sharpe checked against Python, a CAGR of exactly 10%.
- **Golden master (characterisation test).** A fixed 504-bar dataset and the complete recorded result. Unit tests check rules; the golden master checks their *interaction*. A change that moves any number fails the build. If the change is intended, update the expected values in the same commit and explain why: the diff documents the behaviour change.
- **Exact vs tolerant assertions.** `BigDecimal` results are asserted exactly (deterministic everywhere). `double` results get a tolerance (1e-9), because `Math.pow`/`Math.sqrt` may differ in the last bit across CPUs and JDK builds. `StrictMath` would give bit-identical results at some speed cost.
- **Synthetic data in the repo.** A seeded random walk with a slow sine-wave trend: realistic enough to trade, legally fine to commit (no vendor's data), and documented as synthetic in the file header.

## 7. Immutability at the boundaries

`BacktestResult` makes defensive copies (`List.copyOf`) of its lists, and every result type is a record. Callers (the API, the UI, a future comparison feature) can't modify a result after the fact, and results can be cached or shared between threads freely. The engine itself is stateless, with all state local to `run()`, so one instance serves concurrent backtests.

## 8. Build hygiene: the Mockito agent

Mockito instruments classes through a Java agent. It used to attach that agent to the running JVM itself, and newer JDKs warn because dynamic agent loading will be disallowed by default. The POM now:

1. runs `dependency:properties`, which exposes every dependency's jar path as a property (`${org.mockito:mockito-core:jar}`);
2. starts Surefire's and Failsafe's test JVMs with `-javaagent:` pointing at that jar;
3. keeps `@{argLine}` (late property replacement), so tools that also add JVM arguments, like JaCoCo later, still work.

---

## Revision questions

1. Describe the three steps of the event loop. What exactly goes wrong if steps 1 and 3 swap?
2. Why does the engine count ignored signals and rejected orders instead of silently dropping them?
3. Why round buy prices up and sell prices down? What would the opposite policy do to results?
4. Why does `BigDecimal.divide(other)` sometimes throw, and what are two safe alternatives?
5. Why is CAGR `null` for periods under 30 days? Give a numeric example of the distortion.
6. Why compute Sharpe from daily returns even for minute bars? What does √252 assume?
7. Why is profit factor `null`, not infinity, when there are no losing trades?
8. What does a golden-master test catch that unit tests don't? What's the correct workflow when it fails after an intended change?
9. Why are `BigDecimal` metrics asserted exactly but `double` metrics with a tolerance?
10. The SMA strategy loses while buy-and-hold gains 40%. Name two reasons, and one thing you'd try next.

**Next increment:** the backtest API and persistence. `POST /api/backtests` runs and stores a backtest (with its strategy definition as JSON), `GET /api/backtests/{id}` returns it, and the React app gets its first real page: candlesticks with trade markers and the equity curve.