# 008 — Walk-forward backtest of the pricing methods

## Why
Weather contracts have no arbitrage price (incomplete market), so a method can't be checked
against a "true" price; it can only be judged on how its forecasts do across many seasons. The
first real London prices disagree by about £120 on the January call (OU £347 vs about £465 for
the others; PROGRESS Open questions). A walk-forward backtest shows, with the data already
published, which methods are biased, which have intervals that are too narrow, and whether the
differences are larger than the noise of about 25 seasons.

## Scope
In (library only, new package `backtest`; it calls `model` and does not change it, except one
small public addition approved with the plan, listed below):
- **Walk forward, expanding window.** For each target season y in
  `firstTargetSeasonYear..lastTargetSeasonYear`, fit every method on the seasons
  `firstSeasonYear..y − 1` only, predict season y, then compare with the realised season y.
- **The inputs match `POST /price`.** For target y, each method gets exactly what
  `POST /price` would use with `firstSeasonYear`, `lastSeasonYear = y − 1` and
  `targetSeasonYear = y`. That includes the OU fit window `firstSeasonYear-01-01..(y − 1)-12-31`
  (spec 006 amendment D). So the backtest measures the methods the API serves.
- **No look-ahead.** Every day that any method reads for target y is before the first accrual
  day of season y.
- **Methods (5)**:
  - `BURN` and `NORMAL` (specs 003, 005);
  - `DETRENDED_BURN` and `DETRENDED_NORMAL` (specs 004, 005);
  - `OU` (spec 007; caller's `paths`, default 20,000).
  - **OU seed:** a separate seed for each target, `seed + y`. A target's result therefore does
    not depend on which other targets are run.
- **Per target and method, the forecast:**
  - expected payoff (GBP);
  - mean and sd of the index;
  - 5% and 95% index quantiles. These are Hyndman–Fan type 7 (as in `OuSimulation`) of:
    - the training indices for the burn methods (shifted ones for `DETRENDED_BURN`);
    - μ ± 1.6449·σ for the normal methods;
    - the simulated paths for OU.
- **Per target, the realised season:** the index and the payoff, from `SettlementIndex` and
  `HddPayoff`, the same as burn.
- **Scores per target and method:**
  - payoff error = predicted expected payoff − realised payoff;
  - index error = predicted mean index − realised index;
  - inside-90% flag: q05 ≤ realised ≤ q95;
  - **CRPS** of the index forecast, in °C·day:
    - closed form for the normal methods:
      `σ[z(2Φ(z) − 1) + 2φ(z) − 1/√π]`, with `z = (x − μ)/σ`;
    - ensemble form for burn (training indices) and OU (paths):
      `mean|X_i − x| − ½ mean|X_i − X_j|`, computed by sorting in O(n log n).
- **Summary per method, over the n targets:**
  - payoff bias (mean error), its standard error sd/√n, and payoff RMSE;
  - index bias and its standard error;
  - 90% coverage (fraction inside) and the count;
  - mean CRPS;
  - **paired CRPS difference against `DETRENDED_NORMAL`** (mean of the per-target differences
    and its standard error sd/√n). This is the comparison that answers "is OU worse?".
- **Small public addition:** OU's CRPS needs the simulated indices, which `OuSimulationResult`
  does not hold. A small public addition to `OuSimulation` (for example, a method that returns
  the sorted path indices), with the existing `price` delegating to it, so both give
  bit-identical numbers.

Out:
- REST exposure (`POST /backtest`), to come as a later spec 006 amendment, as for OU. A report
  or chart.
- A rolling (fixed-length) window. Risk loading, discounting. CDD. Any new pricing method or any
  change to the OU model (the open questions in PROGRESS stay open; this spec only measures).
- PIT histograms and formal tests (for example, Diebold–Mariano with autocorrelation-robust
  errors). The paired difference and its standard error are enough for now.

## Inputs & outputs
- `WalkForwardBacktest.run(HddContract contract, DailyTemps temps, int firstSeasonYear, int
  firstTargetSeasonYear, int lastTargetSeasonYear, OuSettings ou)` → `BacktestResult`.
  - `ou` is `(int paths, long seed)`. If it is null, OU is skipped and only the four
    season-based methods run.
  - Requires `firstTargetSeasonYear − firstSeasonYear ≥ 10`, so every method (detrended needs 10
    seasons) has the same targets. It also requires
    `firstTargetSeasonYear ≤ lastTargetSeasonYear`. Otherwise `IllegalArgumentException`
    naming the argument and the values.
  - The data must cover every training season and every target season. A missing day raises
    `TemperatureDataException` naming the season and the date.
- `BacktestResult`:
  - `List<TargetOutcome>`: each holds the season year, the realised index and payoff, and for
    each method a `Forecast` (expected payoff, mean, sd, q05, q95, CRPS, inside90);
  - `Map<Method, MethodSummary>` in `Method` declaration order;
  - the inputs.
- Units: °C·day for indices and CRPS, GBP for payoffs.

Example: London, Jan call K 400, tick £20, 1 dp, `firstSeasonYear` 1991, targets 2001..2024
(24 targets; training of 10 to 33 seasons), OU 20,000 paths, seed 42. Nov–Mar K 1800 has
targets 2001..2023, because season 2024 would need March 2025.

## Acceptance criteria
- [x] Given targets 2001..2003 and `firstSeasonYear` 1991, then target 2003 is fitted on
  seasons 1991..2002 only. Its four season-based forecasts equal the direct calls to
  `BurnAnalysis`, `IndexDistributionAnalysis` and `DetrendedBurnAnalysis` on 1991..2002 with
  target 2003. Its OU forecast equals the `OuModelFit` on 1991-01-01..2002-12-31 plus
  `OuSimulation` with seed `seed + 2003`, bit for bit.
- [x] **No look-ahead.** Given data in which every day on or after the first accrual day of
  target y is replaced by an extreme value (for example, 50 °C), then target y's forecasts are
  unchanged (bit-identical) and only its realised index changes. Check this for a Jan contract
  and a Nov–Mar contract.
- [x] **Normal CRPS, known answer.** Given μ = 400, σ = 40 and realised x = 400, then
  CRPS = 40·(2φ(0) − 1/√π) = 40 × 0.2336950 = 9.34780 (tolerance 1e-5). Given σ = 0, then
  CRPS = |x − μ|.
- [x] **Ensemble CRPS, known answer.** Given ensemble {1, 3} and x = 2, then
  CRPS = 1 − ½·1 = 0.5. Given x = 5, then CRPS = 3 − 0.5 = 2.5. Given a single member {4} and
  x = 1, then CRPS = 3. The sorted O(n log n) form equals the direct O(n²) double sum to 1e-9
  on 1,000 random values.
- [x] **Summary, known answer.** Given predicted payoffs [100, 200] and realised [80, 160],
  then payoff bias = 30, its standard error = sd([20, 40])/√2 = 14.1421/1.4142 = 10.0, and
  RMSE = √((400 + 1600)/2) = 31.6228. Given intervals [0, 10] and realised 5 and 12, then
  coverage = 0.5 (1 of 2). Given per-target CRPS differences [1, 3], then the paired mean is 2.0
  and its standard error is 1.0.
- [x] **Sanity check on simulated data.** Given 60 years of temperatures simulated from a known
  OU model with no trend (fixed seed) and the OU method using the true model's fit, then OU's
  90% coverage over 40 targets is within 0.90 ± 3·√(0.9·0.1/40) (about 0.76 to 1.0), and its
  index bias is within 3 standard errors of 0. The seed is fixed before the first run; if this
  fails, escalate rather than change the seed.
- [x] **Reproducible.** Same inputs and seed give bit-identical results. Running targets
  2001..2005 and running 2005 alone give the same forecasts for 2005.
- [x] **Bad inputs.** Given fewer than 10 training seasons for the first target,
  `firstTargetSeasonYear > lastTargetSeasonYear`, or OU paths outside 2..1,000,000, then
  `IllegalArgumentException` naming the argument. A null contract or null temps raises
  `NullPointerException` naming it. A missing day raises `TemperatureDataException` naming the
  season and the date.
- [x] `ou = null`: OU is absent from every forecast and from the summary, and the four
  season-based methods are unchanged.
- [ ] **First real backtest recorded in PROGRESS and DEVELOPMENT-LOG** (London, Jan K 400 and
  Nov–Mar K 1800, 1991 start): the summary table per method, and the paired CRPS difference
  against `DETRENDED_NORMAL` with its standard error.
- [x] All tests green, lint clean. Javadoc on public types. README "Library" section with a
  usage example and a "How to read a backtest" note (n ≈ 24, overlapping training windows,
  differences below about 2 standard errors are not conclusive). CHANGELOG updated.

## Open questions
1. **How to run it on real data before a REST amendment.** Recommended: keep this spec
   library-only and record the first London run through a test-scope runner. Add
   `POST /backtest` later as spec 006 amendment E. Alternative: include the endpoint now (larger
   change, more files).
2. **Expanding vs rolling window.** Recommended: expanding only, which matches `POST /price`
   with a fixed `firstSeasonYear`. Practitioners also use a rolling window of 15–30 years, which
   could be a later option.
3. **OU paths default for the backtest: 20,000 or 100,000.** At 20,000, the Monte Carlo error is
   about 2.2× the API's but still small next to the season-to-season spread. Nov–Mar takes about
   2 s per target instead of about 9 s.
4. **Caution about in-sample choices.** The OU open questions came from looking at 1991–2023, so
   a backtest on the same years is not a fully independent test of any fix chosen afterwards.
   Record this caution in the README note.
