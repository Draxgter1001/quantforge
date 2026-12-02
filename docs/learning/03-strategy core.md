# 03 · Strategy core: signals, strategies, streaming indicators, module boundaries

**Increment goal:** the framework-free heart of the system. A `Strategy` consumes bars one at a time and emits `Signal`s. The first real strategy is an SMA crossover, and Spring Modulith now enforces the module architecture as a test.

| Type | Role |
|---|---|
| `Signal` (sealed: `EnterLong`, `ExitLong`, `Hold`) | what a strategy wants after a bar |
| `Strategy` | stateful, deterministic bar → signal function |
| `StrategyDefinition` / `SmaCrossover` | immutable parameters; factory for fresh instances |
| `SmaCrossoverStrategy` | running instance (package-private) |
| `indicator/Indicator`, `SimpleMovingAverage` | streaming indicators, O(1) per bar |
| `package-info.java` ×4, `ModularityTest` | declared and verified module boundaries |

---

## 1. Sealed types and exhaustive `switch`

`sealed interface Signal permits EnterLong, ExitLong, Hold` tells the compiler the complete set of subtypes. A `switch` over a `Signal` with no `default` must cover all of them, and adding `EnterShort` later breaks compilation everywhere a signal is handled. That's the point: in a trading system, a new case silently falling into `default` (or an `instanceof` chain's final `else`) is a real-money bug.

- **Algebraic data types.** Sealed interfaces + records = *sum types* (one of several variants) whose variants are *product types* (records of fields). Same idea as `enum` with data in Rust, or ADTs in Haskell and Scala.
- **Why not an enum?** Enum constants can't carry per-instance data. `EnterLong("SMA(10) crossed above SMA(30)")` can; later it can carry a suggested stop-loss too.
- **Remember from increment 2:** a public record's canonical constructor must be public. The records nested in `Signal` are implicitly public, so their compact constructors are declared `public`.

## 2. Strategy pattern, plus a factory

- **Strategy pattern (GoF).** The engine depends on the `Strategy` interface; algorithms are interchangeable behind it. Backtest and live trading are two *callers* of the same interface, which is how the "identical code in both modes" guarantee is implemented.
- **Definition vs instance.** `SmaCrossover(10, 30)` is an immutable value (storable as JSON, comparable, shareable). `newInstance()` creates a stateful `SmaCrossoverStrategy` with its own indicators. Sharing one stateful instance between two backtests would interleave their price histories, and results would depend on thread scheduling. One definition, many independent instances: a *factory*.
- **Information hiding.** `SmaCrossoverStrategy` is package-private. Callers can't construct it with inconsistent parameters or depend on its internals; they get a `Strategy` from the definition.

## 3. Determinism and purity

A strategy must produce the same signals for the same bars: no `Instant.now()`, no `Random`, no I/O. Pay-offs:

- backtests are **reproducible**, so a result can be re-run and audited;
- tests are tiny and exact (`isDeterministicAndInstancesAreIndependent`);
- live trading can be **replayed** from recorded bars to debug a decision after the fact.

The module has no Spring imports at all (`package-info` says so). Framework-free domain code is easy to test, survives framework upgrades, and states its rules without infrastructure noise.

## 4. Events vs states: what a crossover really is

"Fast above slow" is a **state**; a crossover is the **event** of that state changing. Getting this wrong produces subtle bugs, each covered by a test:

| Situation | Naive `prev <= 0 && now > 0` | Our side-tracking |
|---|---|---|
| First bar after warm-up, fast already above | may fire an entry (not a crossing) | no signal: no previous side known |
| Above → exactly equal → above | fires a second entry | no signal: equal doesn't change side |
| Flat prices, spread always 0 | — | no signal ever |

The general lesson: model the state explicitly (`side ∈ {-1, 0, +1}`), and derive events from transitions.

## 5. Streaming indicators and look-ahead bias

**Look-ahead bias** means a backtest decision uses information that wasn't available at the time. It's the most common reason a strategy looks great in a backtest and loses money live. Classic causes: computing an indicator over the whole series, using today's close to trade at today's open, or using a "centred" moving average.

Our defence is structural: indicators are **streaming** (`update(x)` then `value()`). Bar *n+1* has physically not been passed in when bar *n* is decided, so no amount of carelessness inside a strategy can peek ahead. The remaining risk lives in the engine (next increment): a signal computed at bar *n*'s close must be executed at bar *n+1*'s open, never at bar *n*'s close.

## 6. The SMA: data structure and numerical analysis

- **Ring buffer + running sum.** Each update is O(1): add the entering value, subtract the leaving one. Recomputing the mean each bar would be O(period).
- **Floating-point drift.** Running sums accumulate rounding error. With huge values passing through the window, the error is easy to see: the verification run for this increment measured a naive running sum off by **3.7 × 10⁻⁴** after values around 10¹² left the window, versus **1.1 × 10⁻¹⁵** with our fix.
- **The fix.** Recompute the sum exactly once per full turn of the ring buffer. That's O(period) every `period` updates: **O(1) amortised**, and error can't accumulate beyond one cycle. (Alternatives: Kahan compensated summation, or `BigDecimal`, which is too slow for indicators.)
- **`double` for indicators, `BigDecimal` for money.** Indicators are statistics where 1e-15 relative error is irrelevant and speed matters. Cash and P&L must be exact.

## 7. Fail fast on contract violations

`SmaCrossoverStrategy` throws if bars arrive out of order or from a different series. Silently continuing would produce *plausible but wrong* signals, the worst kind of bug. The guard lives inside this one strategy for now. When a second strategy needs it, it gets extracted (*rule of three*: don't abstract from one example).

## 8. Why our own SMA instead of ta4j (for now)

- The core must be streaming and framework-free; ta4j is built around its own `BarSeries`/`Num` model.
- An SMA is 60 lines, and its data structure and numerics are worth understanding.
- ta4j moves fast (0.22.x, with breaking changes between minor versions).

ta4j becomes worthwhile for complex indicators (RSI's Wilder smoothing, ATR, Bollinger Bands). It will then sit behind our `Indicator` interface via an *adapter*, so strategies never depend on ta4j's API directly.

## 9. Architecture as a test: Spring Modulith

Each direct sub-package of `com.quantforge` is a module. Its top-level package is the public API; sub-packages (`internal`, `web`, `indicator`) are private. `package-info.java` declares the intended dependency graph:

```text
strategy ──▶ marketdata ◀── alpaca ──▶ common (open)
```

- `allowedDependencies = {}` on `marketdata`: a foundation module depending on nothing. An empty array means *no* dependencies; leaving the attribute out means *unrestricted*.
- `common` is `Type.OPEN`: a small *shared kernel* whose sub-packages anyone may use. It must stay technical and tiny, or it becomes the junk drawer everything depends on.
- `ModularityTest.verify()` analyses the bytecode: no cycles, no access to other modules' internals, no undeclared dependencies. A violating import fails the build in the PR that introduces it. Architecture that lives only in a diagram decays.
- `Documenter` generates PlantUML diagrams into `target/spring-modulith-docs`, documentation that can't drift from the code.

**Why a modular monolith first?** You get the boundaries microservices promise (independent modules, explicit APIs, enforced dependencies) without network calls, distributed transactions or deployment overhead. If a module must ever become a service, its boundary already exists and is verified.

---

## Revision questions

1. What does `sealed` give you that an `abstract class` with three subclasses does not? What happens when a fourth signal type is added?
2. Why is `Signal` not an enum? When would an enum be the better choice?
3. Why does `SmaCrossover` create new `Strategy` instances instead of being the strategy itself? Describe the bug if two backtests shared one instance.
4. Give three ways look-ahead bias can creep into a backtest, and explain how streaming indicators remove one of them by construction.
5. Explain why a running sum drifts, and why recomputing once per buffer cycle is O(1) amortised.
6. Why is "fast above slow" not a signal by itself? Walk through the touch-and-go case.
7. Why does the strategy throw on out-of-order bars instead of skipping them?
8. In Spring Modulith, what's the difference between `allowedDependencies = {}` and omitting the attribute? What is an open module and when is it justified?
9. What are the trade-offs of a modular monolith versus microservices for this project?
10. Why keep the strategy module free of Spring annotations?

**Next increment:** the backtest engine: an event loop, a simulated broker (fill at next bar's open, slippage, fees), positions and the equity curve, and metrics (CAGR, Sharpe, max drawdown, win rate, profit factor).