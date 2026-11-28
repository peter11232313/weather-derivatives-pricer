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
