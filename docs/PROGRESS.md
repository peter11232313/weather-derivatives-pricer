# Progress

_Last updated: 2026-11-29_

## Done
- **Spec 001 — HDD index engine**: merged to `main` via [PR #1](https://github.com/peter11232313/weather-derivatives-pricer/pull/1) (`733d5f3`). CI green on Linux.
  - `HddIndex`, `DailyTemp`/`DailyTemps`, `ParquetTemperatureLoader` (Hardwood); 69 tests; 17/17 criteria ticked.
- **Spec 001 amendment A — physical range check**: merged to `main` via [PR #11](https://github.com/peter11232313/weather-derivatives-pricer/pull/11) (`dfe34e6`); subagents copied into `.claude/agents/` via PR #10.
  - Loader rejects finite `tmax_c`/`tmin_c` outside −90..60 °C inclusive; order: non-finite, Tmax range, Tmin range, `tmin > tmax`.
  - 213 Java tests green; spotless + javadoc clean; 9/9 criteria ticked. Reviewed by `code-reviewer` and `quant-reviewer`: no blockers; test assertions tightened (owner OK).
- **Spec 001 open questions resolved** (PR #2): full-precision index; [ADR 0002](decisions/0002-daily-tmax-tmin-source.md) `mx2t`/`mn2t`; [ADR 0003](decisions/0003-city-value-at-settlement-station.md) station interpolation; `era5-data` skill aligned.
- **Spec 002 — ERA5 → daily station temperatures (data-prep)**: merged to `main` via [PR #3](https://github.com/peter11232313/weather-derivatives-pricer/pull/3) (`8d4806a`); CI green (252 tests on Linux).
  - `python -m dataprep {download,process,publish,build}`; package in `data-prep/src/dataprep/`; London Heathrow in `data-prep/stations.toml`.
  - Folders: `data/raw` (downloads) → `data/processed` (staging) → `data/pricer` (validated; the Java loader reads it).
  - **First real run (2026-11-17)**, London 2024-12-01..31, and manual Java check passed ([PR #4](https://github.com/peter11232313/weather-derivatives-pricer/pull/4)).
  - **1991–1992 processed and published (2026-11-17)**: 1991-01-01..1992-12-30, 730 rows, no gaps; winter 1991/92 HDD(18) 1898.45; Java and Python agree bit for bit. (Ends 12-30 because 1993-01-01 00:00 is not downloaded yet.)
- **Spec 003 — HDD contract payoffs + burn analysis**: merged to `main` via [PR #5](https://github.com/peter11232313/weather-derivatives-pricer/pull/5) (`0e6f861`); CI green.
  - `contract`: `HddContract`, `ContractType`, `SettlementIndex`, `HddPayoff`; `model`: `BurnAnalysis`, `BurnResult`, `SeasonOutcome`.
  - 158 Java tests green; spotless + javadoc clean; 12/12 criteria ticked.
  - Reviewed by `code-reviewer` and `quant-reviewer`. Quant blocker fixed: rounded daily HDD is now computed in exact decimal (rounding the binary double turned ~10% of 0.1 °C ties down). Spec amended and **user-approved 2026-11-17**; [ADR 0004](decisions/0004-settlement-rounding-daily-hdd.md).
  - Smoke run on real London data: January call K=400, tick £20, seasons 1991–1992 → burn £764.05 (unrounded) / £762.00 (1 dp); matches an independent Python calculation.

- **Spec 004 — detrended burn**: merged to `main` via [PR #7](https://github.com/peter11232313/weather-derivatives-pricer/pull/7) (`70dcedf`); CI green.
  - `DetrendedBurnAnalysis`, `DetrendedBurnResult`, `SeasonTrend`; `BurnAnalysis` shares checks/statistics.
  - 195 Java tests green; spotless + javadoc clean; 11/11 criteria ticked.
  - Reviewed by `code-reviewer` and `quant-reviewer`: no blockers; SHOULDs/NITs fixed (slope standard error added, look-ahead note, -0.0 shift, huge ranges fail on data).

- **Spec 002 amendment A — multi-year downloads**: merged to `main` via [PR #8](https://github.com/peter11232313/weather-derivatives-pricer/pull/8) (`e512d11`).
  - `download_years`/`year_chunks`; `--years-per-request` (1–3, default 3); year files split from chunk responses and checked complete.
  - 318 Python tests green; ruff clean; 9/9 amendment criteria ticked. Reviewed by `code-reviewer` (no blockers; SHOULDs/NITs fixed except a pandas 4 `check_freq` test warning).

- **Spec 002 amendment B — per-station observation windows**: merged to `main` via [PR #9](https://github.com/peter11232313/weather-derivatives-pricer/pull/9) (`4cd9fd0`).
  - Registry offsets (London 9 / −15), windowed `daily_extremes`, `needed_span`, edge-day files, window metadata checked by `publish`; Tmin > Tmax under touching windows → midpoint ([ADR 0005](decisions/0005-per-station-observation-windows.md)).
  - 462 Python tests green; ruff clean (incl. a 0.5 °C guard on the midpoint, owner OK). Reviewed by `code-reviewer` (no blockers) and `quant-reviewer` (blocker Tmin > Tmax fixed by the owner's option 3).
  - Manual: London 1991-01-02..1994-12-30 reprocessed (3 midpoint days), published to scratch, loaded by Java (1,459 rows). Monthly HDD new − old: mean −3.94, sd 2.79, range −9.21..+4.25.

- **Spec 005 — index-distribution pricing (normal)**: merged to `main` via [PR #12](https://github.com/peter11232313/weather-derivatives-pricer/pull/12) (`6e3d83a`).
  - `NormalDistribution` (in-house Cody erfc; max relative error 1.7e-13 over −30..10 against a 50-digit reference), `IndexDistributionPricing` (closed forms, caps, σ = 0), `IndexDistributionAnalysis` (`run` ≥ 5 seasons, `runDetrended` ≥ 10), `IndexDistributionResult`.
  - 266 Java tests green; spotless + javadoc clean; 12/12 criteria ticked. Reviewed by `code-reviewer` and `quant-reviewer`: no blockers; overflow NaN fixed, tests added (owner OK).
- **Spec 006 — REST price endpoint**: merged to `main` via [PR #13](https://github.com/peter11232313/weather-derivatives-pricer/pull/13) (`b66bd3c`).
  - Spring Boot 4.1.3 web starter (Gradle platform; junit stays 6.1.3). `POST /price` (burn, normal, detrended burn and normal), `GET /health`; strict JSON; 400/404/422/500 plus Spring's 404/405/406/415 with headers; localhost only; `bootRun` from the repo root.
  - 368 Java tests green; spotless + javadoc clean; 15/15 criteria ticked. Reviewed by `code-reviewer` (blocker: `"type": 1` priced a PUT, fixed test-first) and `quant-reviewer` (no blockers; README notes on reading the numbers).
  - Manual: live server on London 1991–2001 gave the same prices as the library (Jan K400 burn £436.00, normal £456.17; detrended to 2002 £614.60 / £637.95).
  - **Re-reviewed 2026-11-24 with the upgraded reviewers** (VERDICT format, new `met-reviewer`; PR #14): `code-reviewer`, `quant-reviewer` and `met-reviewer` all `VERDICT: PASS`, no blockers, so no fixes. 368 Java tests green (solo `--rerun`), spotless clean. Quant reproduced the London prices above to the cent; met reproduced the spec's worked example (burn £160, normal £225.675833). Non-blocking findings are under Open questions.
- **Spec 001 amendment B — observation-window metadata check**: merged to `main` via [PR #16](https://github.com/peter11232313/weather-derivatives-pricer/pull/16) (`9ac307a`). Reviewed by `code-reviewer` and `met-reviewer`: both `VERDICT: PASS` in round 1; SHOULDs/NITs fixed (DailyTemp wording, ADR 0005 note, zstd test guard).
  - `ParquetTemperatureLoader` requires `tmax_window_start_utc_h` / `tmin_window_start_utc_h` (same rules as `publish`), after the column checks, before rows; else `TemperatureDataException` (API 422). Form only, not per city. Fixtures write 0 / 0 by default (`writeTemps`, `writeQuery`). `DailyTemp`/`DailyTemps`/`HddIndex` Javadoc: settlement days (ADR 0005).
  - 409 Java tests green (41 new); spotless + javadoc clean; 12/12 criteria ticked.
  - Manual: real `data/pricer/london.parquet` (9 / −15) loads, 4,016 rows, 1991-01-02..2001-12-30.
- **Spec 006 amendment A — look-ahead guard**: merged to `main` via [PR #18](https://github.com/peter11232313/weather-derivatives-pricer/pull/18) (`7e365e6`). Reviewed by `code-reviewer` and `quant-reviewer`: both `VERDICT: PASS` in round 1; quant SHOULD fixed (target before the window is a hindcast, not a walk-forward back-test; README `+2` note for long periods).
  - `POST /price` rejects `firstSeasonYear ≤ targetSeasonYear ≤ lastSeasonYear` with 400 (before `load()`); target before the window allowed; library unchanged. One test input changed (CALL row target 2001 → 2000, owner OK).
  - 414 Java tests green (5 new); spotless + javadoc clean; 7/7 criteria ticked.
- **Spec 006 amendment B — `priceGbp` renamed `expectedPayoffGbp`**: merged to `main` via [PR #21](https://github.com/peter11232313/weather-derivatives-pricer/pull/21).
  - JSON only, **breaking**, no alias: `burn`/`normal` (also under `detrended`) now send `expectedPayoffGbp`; library names unchanged (`BurnResult.burnPriceGbp`).
  - 423 Java tests green (9 new: 2 endpoint + 7 for the recursive `assertNoFieldAnywhere`); spotless + javadoc clean; 4/4 criteria ticked.
- **Spec 006 amendment C — settlement currency, trend t-stat, normal skewness**: merged to `main` via [PR #27](https://github.com/peter11232313/weather-derivatives-pricer/pull/27) (`9066baf`).
  - `pricer.settlement-currency.<city>` (default `london=GBP`, only GBP accepted); unconfigured city → 404 before any file is read; response `currency`.
  - `detrended.slopeTStat` / `slopeSignificant` (|t| ≥ 2, rule of thumb); `normal.seasonCount` / `indexSkewness` (G1), plain and detrended. Prices unchanged.
  - 459 Java tests green (45 new); spotless + javadoc clean; 10/10 criteria ticked. Review round 1: code BLOCKED on float equality for skewness (fixed test-first), quant PASS with SHOULDs (fixed). Round 2: both `VERDICT: PASS`.
- **Spec 007 — daily temperature simulation (seasonal OU, library)**: merged via PR #28 (06e90e3).
  - `SeasonalMean`, `OuModel`, `OuFitDiagnostics`, `OuModelFit` (QR least squares, φ on consecutive-day pairs, monthly σ, exact-fit rule), `OuSimulation` / `OuSimulationResult` (seeded `L64X128MixRandom`, stationary start, type-7 quantiles); `DailyTemps.find`, `SettlementIndex` list overload.
  - 538 Java tests green (79 new); spotless + javadoc clean; 10/10 criteria ticked. Review round 1: `code-reviewer`, `quant-reviewer`, `met-reviewer` all `VERDICT: PASS`; SHOULD/NITs taken: direct `HddIndex` bitwise test, Tmax = Tmin rounding test, `sigmaC` null name, README hindcast/trend caveat. Quant reproduced a Jan call (£597.01 closed form vs £594.95 ± 1.99). Owner OKs: AC2 at 4 computed standard errors; the two additions outside `model`; `(DailyTemps) null` cast in one existing test; a test's day count corrected (2000 is a leap year).
  - Timing, 1M paths × 90 days: 8 s unrounded; 1-dp rounding 226 s → 60 s after skipping the decimal mean when Tmax = Tmin.
- **London 1991-01-02..2001-12-30 published (2026-11-21)** with the 09–09 windows from the years downloaded so far: 4,016 rows, 9 midpoint days. 10 seasons, tick £20, 1 dp: Jan call K400 burn £436 (se £178), normal £456; Nov–Mar call K1800 burn £1,458 (se £509), normal £1,482. Detrended slopes not significant (Jan −0.077 ± 0.134 °C/yr); a 2026 target extrapolates noise.
- **London 1991-01-01..2024-12-31 published (2026-11-29)**: download finished; the last request was the 1990-12-31 edge day, then `build` reprocessed with the 09–09 windows and published. 12,419 rows, no gaps or duplicates; 19 midpoint days (Tmin > Tmax adjusted), none left; Tmax −4.1..35.25 °C, Tmin −11.2..22.9 °C, mean T ≈ 10.6 °C. ERA5's grid value stays well below Heathrow's 40.2 °C of July 2022 (smoothing of extremes; little effect on HDD).
  - Manual Java contract check (README, spec 002): `ParquetTemperatureLoader` on `data/pricer` loads 12,419 days; every Tmax/Tmin equals the Python read bit for bit (0 differences).
- **Spec 006 amendment D — OU price in `POST /price`**: merged to `main` via [PR #29](https://github.com/peter11232313/weather-derivatives-pricer/pull/29) (`a024d10`).
  - Optional `ou` {paths 2..200,000, default 100,000; seed required; needs `targetSeasonYear`}; OU checks right after the look-ahead guard (before currency and load); fit on the calendar years of the window (≤ 100), trimmed after a year-crossing hindcast season; fit shortfall → 422; `varianceRatio` vs `detrended.normal` with a 0.8–1.2 flag.
  - 608 Java tests green (70 new incl. parameterized cases); spotless + javadoc clean; 12/12 criteria ticked. Review round 1: code PASS, quant BLOCKED (hindcast leak at target first − 1 for Nov–Mar seasons) → fixed test-first; minimum 2 paths; ratio n − 1 bias documented. Round 2: both `VERDICT: PASS`; NITs taken.
  - Owner OKs: four existing-test edits (field sets gain `ou`, trailing `null`); `paths` 1 moved to the rejected cases.

## Next
1. First real London prices on 1991–2023 seasons through `POST /price`: burn, normal, detrended (target 2024) and OU, with the variance ratio.
2. ERA5-vs-Met Office station bias check (needs observed Heathrow data).
3. Later: CDD index, collars/strips; kernel-density amendment to spec 005; harmonic σ or conditional start for the OU model.

## Open questions
**Spec 007 review findings (non-blocking; owner to decide)**
- met SHOULD: τ = day of year / 365.25 (approved spec) shifts the season by about a day in leap years and steps at year end; about ±1 °C·day in shoulder months. Alternative: continuous phase τ = days since firstDay / 365.25.
- ~~quant SHOULD (before the API shows the OU price): simulated vs historical index variance~~ → spec 006 amendment D (`varianceRatio`, 0.8–1.2 flag).
- quant QUESTION: add the per-month mean of X as a fit diagnostic (bias left by K = 2).
- met QUESTION: report the trend's standard error (b is poorly identified on short windows).
- ~~NIT: `OuModelFit.fit` has no upper bound on the window length~~ → the API caps it at 100 years (amendment D); the library is unchanged.
- Amendment D later: a 200,000-path request runs synchronously (about 12 s); add a timeout or async pricing if the API is ever exposed beyond localhost. No test pins the 422 when the hindcast trim leaves too few days (same mapping as any fit shortfall).

**Data guards**
- A winter-only file in °F (or tenths of °C on cold days) passes the −90..60 °C check and gives a near-zero HDD. Our pipeline always writes °C; a whole-file plausibility check or a units field in the metadata (checked by Java) would close it (quant review of spec 001 amendment A).

**Pricing conventions (from quant review, deferred)**
- Some term sheets round the daily mean temperature rather than daily HDD; add a `RoundingTarget` option when a contract needs it (ADR 0004).
- Leap-day policy for historical seasons (keep 29 Feb vs drop / match target day count).
- Detrending (quant review of spec 004): fit the trend on a longer/wider series than the contract months; a uniform shift moves only the mean, not the cold tail; guard far-future targets.

**Spec 006 re-review findings (2026-11-24, non-blocking; owner to decide)**
- ~~met SHOULD: loader ignores the window metadata~~ → spec 001 amendment B (also fixed the `DailyTemp`/`DailyTemps`/`HddIndex` "UTC calendar day" Javadoc).
- met SHOULD (rest): the `era5-data` skill still describes the old 01:00..00:00 day; AGENTS.md "Dates are LocalDate in UTC" kept by owner decision.
- Loader checks only the form of the windows; a valid-but-wrong-city file loads (needs a Java station registry).
- ~~quant SHOULD: responses are labelled GBP for any city with a file~~ → spec 006 amendment C (currency map, GBP only). A € city needs the `…Gbp` amount fields renamed first.
- ~~quant SHOULD: normal price has no fit diagnostics~~ → spec 006 amendment C (`seasonCount`, `indexSkewness`).
- ~~Both: in-window `targetSeasonYear` accepted silently~~ → spec 006 amendment A (400). ~~Quant: rename `priceGbp` → `expectedPayoffGbp`~~ → spec 006 amendment B. ~~Quant: flag detrended prices when |b|/SE(b) < 2~~ → spec 006 amendment C (`slopeTStat`, `slopeSignificant`). Met: should the response show the last ERA5-final (non-ERA5T) date?
- code NITs: spec says the 404 message names the path but the API names the city only (better; amend the spec); 422 bodies include the full file path.

**Repo housekeeping**
- 2026-11-26: review follow-up tests moved out of `test_review_fixes.py`, `test_download_review.py` and `PriceEndpointReviewFollowUpsTest.java` into their module test files (pure move; 462 Python / 414 Java tests unchanged).
- 2026-11-25: 13 merged remote branches deleted; GitHub "automatically delete head branches" turned on, so merged PR branches go away on their own (delete the local branch after `git pull`).
- Parallel reviewers running Gradle in the same `pricer/build` crash with `EOFException` / `NoSuchFileException in-progress-results-generic.bin`; run the test suite once alone.
- Subagents `code-reviewer`, `planner`, `test-writer` copied (not moved) into `.claude/agents/` (2026-11-20); the originals stay in `~/.claude/agents/`. Inside this repo the project copies take precedence, so edit those.
- Java is not on PATH in Claude Code's shell; commands use `JAVA_HOME` = `C:\Program Files\Java\jdk-21.0.12.1`. Restart Claude Code to pick it up.
- A stray duplicate `data/raw/fac03129d536eaa266a41c6b21829289.zip` (1992 again) can be deleted by the user.
