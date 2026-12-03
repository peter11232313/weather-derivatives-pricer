# 007 — Daily temperature simulation (seasonal Ornstein–Uhlenbeck)

## Why
Burn and the normal index model (specs 003–005) use one number per past season, so 10–30
seasons is all the information they get. A daily model uses every day of the history (about
12,000 for London 1991–2023). It separates the seasonal cycle, the trend, day-to-day
persistence and the seasonal volatility, and gives a full distribution of the settlement index
for any contract. That is the standard approach in the weather-derivatives literature (Alaton,
Djehiche & Stillberger 2002; Benth & Šaltytė-Benth 2007).

## Scope
In (library only, package `model`, plus two small public additions approved with the plan:
`DailyTemps.find(LocalDate)` → `Optional<DailyTemp>`, so the fit skips gaps without catching an
exception, and `SettlementIndex.indexHddDegC(HddContract, List<DailyTemp>)`, to which the existing
method delegates, so simulated paths use the same index code):
- **Daily mean** T_t = (Tmax + Tmin) / 2 (AGENTS.md), on settlement days (ADR 0005).
- **Seasonal mean** S(t) = a + b·y + Σ_{k=1..K} [c_k cos(2πk·τ) + s_k sin(2πk·τ)], with
  y = years since the first day of the fit and τ = day of year / 365.25 (so a leap day fits in),
  K = 2. Fitted by ordinary least squares on all days of the fit window.
- **Deseasonalised AR(1)**: X_t = T_t − S(t), X_t = φ·X_{t−1} + σ_m(t)·ε_t, ε_t i.i.d. N(0, 1).
  This is the exact daily discretisation of an Ornstein–Uhlenbeck process, with mean-reversion
  speed κ = −ln φ per day. φ is fitted by OLS without intercept on pairs of consecutive days
  (a gap breaks the pair; it does not join the days around it).
- **Seasonal volatility**: one σ per calendar month, σ_m = the sample standard deviation (n − 1)
  of the AR(1) residuals r_t = X_t − φ·X_{t−1} whose day t falls in month m.
- **Monte Carlo pricing** of an `HddContract` for a target season: `paths` independent paths over
  the contract's accrual days.
  - The start value X_0 (the day before accrual) is drawn from the stationary distribution
    N(0, σ_m² / (1 − φ²)) of that day's month. It is not set to 0, which would understate early
    variance. This is exact for a constant σ; with monthly σ it is the usual approximation,
    because the process forgets its start within a few days (φ^7 ≈ 0.2 for φ = 0.8).
  - The trend is extrapolated to the target season.
  - Each simulated day becomes a `DailyTemp` with Tmax = Tmin = T, so `SettlementIndex` and
    `HddPayoff` give the index and payoff unchanged, including settlement rounding and the cap.
- **Reproducible**: the caller passes the seed (AGENTS.md); same seed and inputs give a
  bit-identical result on the same JVM. Generator: the JDK's `L64X128MixRandom` via
  `RandomGeneratorFactory.of(..).create(seed)` and `nextGaussian()`. The generator is a
  specified algorithm; `nextGaussian`'s ziggurat is only an implementation note in the JDK, so
  results across JVM vendors are not promised (decision 6). No new dependency.

Out:
- REST exposure (a later spec 006 amendment), CDD, harmonic or GARCH volatility, non-normal or
  fat-tailed residuals.
- Conditioning on the latest observed temperature (in-period pricing), risk loading,
  discounting, market calibration.
- Look-ahead guards (the library allows any target; the API amendment will add them, as
  amendment A did).

## Inputs & outputs
- `OuModelFit.fit(DailyTemps temps, LocalDate firstDay, LocalDate lastDay)` → `OuModel`
  - Coefficients a, b, c_1, s_1, c_2, s_2; φ; σ_jan..σ_dec (°C).
  - Fit diagnostics: day count, pair count, residual lag-1 autocorrelation.
  - Requires at least 3 × 365 days in the window and at least 20 residuals in every calendar
    month; otherwise `IllegalArgumentException` naming the shortfall. A missing day inside the
    window is skipped, not an error. The burn models need every day, but a gap only breaks an
    AR pair here.
- `OuSimulation.price(OuModel model, HddContract contract, int targetSeasonYear, int paths, long
  seed)` → `OuSimulationResult`:
  - `expectedPayoffGbp` (mean over paths), `stdErrorGbp` (sd / √paths), `payoffStdDevGbp`;
  - `meanIndexHddDegC`, `sdIndexHddDegC`; the 5% / 50% / 95% index quantiles;
  - `paths`, `seed`.
  - `paths` must be in 1..1,000,000.
- Units: °C, °C·day, GBP; dates are settlement days (`LocalDate`).

Example (London, Jan call K = 400, tick £20): fit 1991–2023, price target season 2024 with
100,000 paths and seed 42 → expected payoff, its MC standard error and the index quantiles,
alongside the burn and normal prices for the same contract.

## Acceptance criteria
- [x] Given a noise-free series T_t = S(t) built from known a, b, c_k, s_k (σ = 0 in the data), when fitted, then every coefficient is recovered to 1e-9.
- [x] Given a series simulated from known parameters (a = 10, b = 0.03 °C/yr, c_1 = −7, s_1 = −2, c_2 = 0.5, s_2 = 0.3, φ = 0.8, σ_m = 2.0 + 0.5·cos(2π(m−1)/12)) over 40 years with a fixed seed, when fitted, then each recovered parameter is within 4 standard errors of the truth, with each standard error computed in the test from the true parameters (φ: about ±0.02; σ_m: ±4·σ_m/√(2(n_m − 1)), n_m = residuals in month m). The seed is fixed before the first run; if the test fails, escalate rather than change the seed.
- [x] Given a window with a one-week gap, then φ uses only consecutive-day pairs (pair count = day count − number of runs) and the fit still succeeds; given fewer than 3 × 365 days or fewer than 20 residuals in a month, then `IllegalArgumentException` naming the shortfall.
- [x] Given σ_m = 0 for all months, when simulated, then every path is identical and the index equals the hand-computed Σ max(0, base − S(t)) over the accrual days (one day: S(t) = 12 °C, base 18 → 6.0 °C·day; tolerance 1e-12).
- [x] Given a swap, constant σ, all days far below base (no HDD floor active), N accrual days, then E[index] = Σ (base − S(t)) exactly, and Var[index] = σ²/(1 − φ²) · Σ_i Σ_j φ^|i−j|. Hand value for N = 2, φ = 0.5, σ = 2: Var = (4 / 0.75)·(2 + 2·0.5) = 16.0. The MC mean and variance with 200,000 paths are within 4 MC standard errors of these.
- [x] Given the same model, contract, paths and seed, then two runs give bit-identical results; given a different seed, then the expected payoff differs.
- [x] Given a capped call, then every path's payoff is ≤ the cap and the result's maximum equals the cap when the cap binds; daily-HDD rounding (`dailyHddDecimals`) is applied as in `SettlementIndex`.
- [x] Given a target season in a leap year whose accrual includes 29 Feb, then that day is simulated (accrual day count = 29 for February).
- [x] Given `paths` outside 1..1,000,000, a null argument, or a target season whose accrual period is outside `LocalDate` range, then `IllegalArgumentException` / `NullPointerException` naming the argument.
- [x] All tests green (known-answer tests for the fit and the variance formula); Javadoc on public types; README "Library" section with a short usage example; CHANGELOG, PROGRESS, DEVELOPMENT-LOG updated.

## Decisions (approved 2026-11-28)
1. K = 2 harmonics for the mean and one σ per calendar month: standard and transparent. A
   harmonic σ(t) would be smoother but harder to read; it stays out of scope.
2. Default paths for later API use (not fixed by the library): 100,000, which gives an MC
   standard error of about 0.3% of the payoff sd.
3. Stationary start X_0, not X_0 = 0: correct for pricing before the season. A conditional start
   (latest observed X) is out of scope for now.
4. (Planner, 2026-11-29) AC2 tolerances: the first draft's ±0.01 for φ and ±0.1 for σ_m were only
   about 2 standard errors at 40 years (about a 25% chance of a false failure), so AC2 now uses
   4 standard errors computed from the true parameters.
5. (Planner, 2026-11-29) `DailyTemps.find` and the `SettlementIndex` list overload are approved
   outside `model`; existing tests are unchanged.
6. (Review round 1, 2026-11-29) Reproducibility is promised on the same JVM only, as the code's
   Javadoc says; the draft's "does not change with the JVM vendor" overstated the JDK's contract.

## Amendment A — yearly random effect (approved 2026-12-03)

### Why
On London Nov–Mar the OU simulated index variance is about 0.65 of the historical one (spec 006
amendment D `varianceRatio`). In the spec 008 backtest, OU's 90% range covered only 17 of 23
seasons (0.74), and most misses were winters colder than its 95% point. The cause is known: a
daily AR(1) forgets in days (φ ≈ 0.8), so it has no year-to-year persistence. A cold winter is
cold for months, and the model averages that away. The owner chose a model fix (2026-12-03): a
season-level random shift of the mean. The January trend question is closed without change,
because the backtest showed OU had the best January CRPS.

### Scope
In (library, `domain.pricing`, plus the API and backtest wiring):
- **Model.** In a simulated target season, T_t = S(t) + U + X_t.
  - S and X are as in spec 007.
  - U ~ N(0, σ_U²) is drawn once per path and added to every accrual day of that path.
  - U is independent of X.
  - With σ_U = 0 the model is exactly spec 007's.
- **Estimation (method of moments, per contract).** A new `OuYearlyEffect.estimate(OuModel model,
  DailyTemps temps, OuFitWindow window, HddContract contract)` returns a record: `sigmaUC`,
  `seasonCount`, `observedVarianceC2`, `arImpliedVarianceC2`.
  - **Seasons used:** every historical season whose accrual days all lie in the fit window and
    all have data. A season with any missing day is skipped.
  - **X̄_s** is the mean deseasonalised value X = T − S(t) over season s's accrual days, using
    the fitted S.
  - **`observedVarianceC2`** = sample variance (n − 1) of the X̄_s.
  - **`arImpliedVarianceC2`** = the variance of the mean of the fitted AR(1) over one such
    season, computed exactly. The start is stationary in the month before accrual; then the
    covariance recursion with φ and the monthly σ over the accrual days, in day order. It is not
    simulated.
  - σ_U² = max(0, observed − AR-implied).
  - With fewer than `MIN_SEASONS` usable seasons (open question 2), σ_U = 0 and `seasonCount`
    says why.
  - **Exact-fit rule** (decision, 2026-12-03): if √`observedVarianceC2` ≤
    `OuModelFit.EXACT_FIT_RELATIVE_RMS` × the RMS of T over the used accrual days, σ_U = 0, as
    the fit's own exact-fit rule. Rounding noise on noise-free data then gives exactly 0, not
    about 1e-15. The variances are reported in every case.
- **Simulation.**
  - `OuSimulation.simulate(model, contract, target, paths, seed, yearlyEffect)` adds U per path.
  - U comes from a **second** generator, `L64X128MixRandom` seeded with `~seed` (bitwise not),
    so the X paths, and every result with σ_U = 0, stay bit-identical to today.
  - The existing signatures keep working with σ_U = 0.
- **API and backtest.**
  - `POST /price`'s `ou` result and `POST /backtest`'s OU method use the yearly effect (open
    question 1).
  - The estimate uses the same fit window as the OU fit (`OuFitWindow`). In the backtest, each
    target estimates σ_U on its own training window only, so there is no look-ahead.
  - `POST /price` adds `ou.model.yearlyEffect`: `{sigmaUC, seasonCount, observedVarianceC2,
    arImpliedVarianceC2}`.
  - `varianceRatio` is then computed from the new simulated sd.
- **Docs.** README "How to read the numbers" explains the yearly effect and the in-sample
  caution.

Out:
- A slow second AR component; a per-month trend (question A closed); fat tails.
- Choosing σ_U by backtest score: that would tune on the same years.
- Conditioning U on the observed season so far (in-period pricing).

### Inputs & outputs
- **Example (London Nov–Mar K 1800, 1991–2023, target 2024).** Today the variance ratio is
  0.65. The expected σ_U is the gap between the observed and AR-implied variance of the
  season-mean deseasonalised temperature; the implementation records the actual numbers. With
  that U, the ratio should move close to 1. That is close to an in-sample identity, so it is
  not evidence. The out-of-sample evidence is the backtest.

### Acceptance criteria
- [x] **AR-implied variance, known answer.** For a constant σ = 2 °C, φ = 0.5 and a 2-day season,
  Var(X̄) = σ²/(1 − φ²) · (2 + 2φ)/4 = 4/0.75 · 3/4 = 4.0 (tolerance 1e-12). For φ = 0, a
  31-day month gives σ²/31. The exact recursion equals the closed form
  σ²/(1 − φ²) · [n + 2Σ_{k=1}^{n−1}(n − k)φ^k]/n² for a constant σ, n = 1..60, to 1e-12.
- [x] **Estimate on simulated data.** Given 60 years simulated from a known model, the AR(1) of
  London's φ and σ plus a true yearly effect σ_U = 1.0 °C (fixed seed), then the estimate is
  within 1.0 ± 3 standard errors. Given the same model with σ_U = 0 on a Nov–Mar contract
  (59 seasons), σ̂_U² ≤ 3·SE(observed variance), with the SE computed in the test from the true
  model (V·√(2/58), about 0.24 °C²). The seed is fixed before the first run; if this fails,
  escalate.
- [x] **Seasons used.** Given a fit window with one season missing a day, that season is skipped
  and `seasonCount` is one lower. A season crossing the window's end is not used.
- [x] **σ_U = 0 is today's model.** Given σ_U = 0, `simulate` with the yearly effect is
  bit-identical to today's `simulate`, for every field.
- [x] **U is applied per path.** Given a noise-free model (σ = 0, φ = 0) and σ_U = 1, then the
  simulated index sd equals the sd implied by U alone: index = Σ_t max(0, base − S − U). For an
  all-heating season it is n_days · σ_U to Monte Carlo tolerance. The mean shifts only through
  the HDD kink.
- [x] **Reproducible.** The same seed gives bit-identical results; U is drawn from the `~seed`
  generator.
- [x] **API.**
  - `POST /price` with `ou` reports `ou.model.yearlyEffect`, and its price equals the library's
    `simulate` with the estimated effect, bit for bit.
  - `POST /backtest` OU uses a per-target estimate from that target's training window, and
    parity with `WalkForwardBacktest.run` still holds.
  - Existing tests that pin OU numbers to the old model are updated to the new call (owner OK,
    open question 3).
- [x] **London, recorded, not a pass criterion.** Re-run `runLondonBacktest` and record the
  following before and after in PROGRESS and DEVELOPMENT-LOG:
  - Jan and Nov–Mar OU coverage, mean CRPS and paired difference;
  - the Nov–Mar variance ratio and σ_U for target 2024.

  With the in-sample caution: the question was raised on these years.
- [x] All tests green, lint clean, Javadoc on public types; README, CHANGELOG, PROGRESS and
  DEVELOPMENT-LOG updated; PROGRESS Open questions A and B closed.

### Open questions
1. **Always on, or a switch.** Recommended: always on for OU in `/price` and `/backtest`. It is
   the model fix, and σ_U = 0 falls out where the data show no excess. Alternative: a request
   flag `yearlyEffect` (default off), which keeps today's OU numbers and leaves the known bias
   in by default.
2. **Minimum seasons for an estimate.** Recommended: 10, as the detrended methods use; fewer
   gives σ_U = 0. A variance from fewer than 10 points is too noisy (about ±45% at 10).
   Alternative: 5.
3. **Test changes.** Tests that pin OU numbers to today's model are mainly spec 006 amendment D's
   OU parity, the 009b and backtest parity tests, and any exact OU values. Recommended: update
   their expected path to the new call (library `simulate` with the estimated effect), with no
   weakening. Approving this amendment approves those edits; the plan will list them.
4. **Where U is estimated: the accrual months only, or the whole season block.** Recommended:
   accrual days only (the contract's own months), consistent with what is priced. Alternative:
   all days of each year, which mixes seasons.

### Decision
Owner OK 2026-12-03, all recommendations: always on for OU in `POST /price` and
`POST /backtest`; at least 10 usable seasons, otherwise σ_U = 0; tests pinning today's OU numbers
move to the new call (listed in the plan, no weakening); U estimated on the contract's accrual
days only. PROGRESS question A (per-month trend) closed without change.

Planner findings (owner OK 2026-12-03):
5. The σ_U = 0 test bound "≤ 0.3 °C" would fail by chance about 40% of the time (January) or 12%
   (Nov–Mar). It is replaced by a Nov–Mar test with σ̂_U² ≤ 3·SE(observed variance), the SE
   computed from the true model; same approach as spec 007 decision 4.
6. Exact-fit rule: σ_U = 0 when the observed spread is at rounding level (Scope, Estimation),
   so noise-free data keep bit-identical OU paths.
7. The fitted φ and σ absorb part of a yearly effect, so σ̂_U is biased low; small when U sits
   only on the accrual days, larger on real data. In-sample, AR-implied + σ_U² still matches
   the observed variance. The README says so.

Results (2026-12-03, London, training from 1991, tick £20, 1 dp, OU 20,000 paths, seed 42;
recorded, not a pass criterion; the question was raised on these years):
- Walk-forward Nov–Mar K 1800, 23 targets: OU coverage 17/23 → 18/23, mean CRPS 81.99 → 80.86,
  paired vs DETRENDED_NORMAL −1.09 ± 7.73 → −2.23 ± 7.35, payoff bias −£374 → −£233. In the
  expected direction but within noise (one more season of 23 covered).
- Walk-forward Jan K 400, 24 targets: OU CRPS 23.18 → 23.22, paired −2.35 → −2.32 ± 1.41,
  coverage 22/24 unchanged.
- `POST /price` target 2024 (1991–2023, 100,000 paths): Nov–Mar σ_U 0.486 °C (32 seasons,
  observed 0.657, AR-implied 0.420 °C²), variance ratio 0.65 → 1.01, OU £396.11 → £573.0;
  Jan σ_U 0 (33 seasons, observed 1.735 < AR-implied 1.842 °C²), price unchanged (£346.6).
- Quant review (round 1, PASS) reproduced the London σ_U independently (Nov–Mar 0.48648 °C,
  Jan 0) and the £573 price from the sd change; σ_U ≈ 0.26–0.64 °C at ±1 SE (32 seasons).
