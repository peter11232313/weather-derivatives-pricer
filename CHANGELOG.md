# Changelog

## Unreleased

### Changed
- pricer (spec 009b, ADR 0006): hexagonal ports and use case. `POST /price` goes controller →
  `PriceWebMapper` → `PriceContractUseCase` (`PriceContractService`, plain Java) → mapper; the
  Parquet `TemperatureSource` (`ParquetTemperatureSource`) reports an invalid name or a missing
  file as `CityNotFoundException`; `PricingConfig` wires the beans. `PriceService` and
  `TemperatureSourceConfig` are removed. The API and the backtest share one OU fit window
  (`OuFitWindow`). No behaviour change: 17 error and price responses byte-identical,
  backtest tables identical. Library callers: `CityNotFoundException` and
  `InvalidRequestException` are now in `domain.exception`, and with `TemperatureDataException`
  extend the new abstract `PricerException`; `TemperatureSource` is in `application.port.out`,
  `PricerProperties` in `config`.
- pricer (spec 009a, ADR 0006): packages follow the hexagonal layout. `index`, `contract`,
  `model` and `backtest` are now `domain.index`, `domain.contract`, `domain.pricing` and
  `domain.backtest`; `TemperatureDataException` is in `domain.exception`; `data` is
  `adapter.out.file`; `api` is `adapter.in.web`; `PricerApplication` is in the root package.
  No behaviour change: the same 706 tests pass, `POST /price` and `runLondonBacktest` give
  identical output. Library callers update their imports.

### Added
- MIT licence (`LICENSE`).
- pricer (spec 006 amendment F): `GET /cities` lists the configured cities with currency, data
  range (`firstDay`, `lastDay`, `dayCount`) or `unavailableReason` (`no_data` / `data_error`); one
  bad file marks only that city, and no message or path is exposed. `ListCitiesUseCase`,
  Spring-free `ListCitiesService`, `CitiesController`. Library: `DailyTemps.firstDay()` /
  `lastDay()`. For the MCP server's `list_cities` tool. No new dependency.
- pricer (spec 007 amendment A): OU yearly random effect. Each simulated season adds one shift
  U ~ N(0, σ_U²), σ_U estimated per contract on the fit window by the method of moments
  (`OuYearlyEffect`; exact AR(1)-implied variance; 0 with fewer than 10 seasons or no excess).
  Used by `POST /price` (new `ou.model.yearlyEffect`) and the backtest (per target, on its
  training window). U comes from a second `~seed` generator, so σ_U = 0 is bit-identical to
  spec 007. **Changes OU prices** where σ_U > 0: London Nov–Mar 2024 £396 → £573, variance
  ratio 0.65 → 1.01. No new dependency.
- pricer (spec 006 amendment E): `POST /backtest` serves the spec 008 walk-forward backtest:
  per-method summaries (bias ± SE, RMSE, 90% coverage, mean CRPS, paired CRPS difference vs
  DETRENDED_NORMAL) and per-target forecasts, the same numbers as `WalkForwardBacktest.run`.
  Optional `ou` (seed required, paths default 20,000, `paths × targets ≤ 500,000`). Errors as
  `POST /price`, every 400 before any data are read. Hexagonal: `RunBacktestUseCase`,
  Spring-free `RunBacktestService`, `BacktestController`/`BacktestWebMapper`. Library:
  public `WalkForwardBacktest.checkArguments` (called by `run`). No new dependency;
  `POST /price` unchanged.
- pricer (spec 009b): `OuFitWindow` and `LookAheadGuard` (domain), the public `OuVarianceRatio`,
  and `ArchitectureTest` rules A6–A10 (framework-free and inward-only application layer;
  controllers use inbound ports only; inbound adapters never use outbound ones; adapters never
  use `config`), each tested on a breaking fixture. No new dependency.
- pricer (spec 009a): `ArchitectureTest` checks a framework-free domain, inward-only domain
  dependencies, no hidden clock or randomness in the domain, no package cycles, and no
  `adapter.out` → `adapter.in` dependency; each rule is also tested on a breaking fixture.
  New test-only dependency: ArchUnit 1.5.1 (core library).
- pricer (spec 008): walk-forward backtest (library, package `backtest`).
  `WalkForwardBacktest.run` fits BURN, NORMAL, DETRENDED_BURN, DETRENDED_NORMAL and (optional)
  OU on the seasons before each target, with the same inputs as `POST /price`, and scores each
  forecast against the realised season: CRPS (closed-form normal; sorted O(n log n) ensemble
  form), inside-90% flag, payoff and index errors. `MethodSummary` gives bias ± SE, RMSE,
  coverage, mean CRPS and the paired CRPS difference against DETRENDED_NORMAL. New
  `OuSimulation.simulate` / `OuSimulationPaths` (sorted path indices; `price` delegates, results
  bit-identical); `NormalDistribution` and `OuSimulation.quantileType7` are now public. Gradle
  task `runLondonBacktest` prints the London tables. No new dependency.
- pricer (spec 006 amendment D): `POST /price` accepts an optional `"ou": {"paths", "seed"}`
  (seed required, paths 2..200,000, default 100,000; needs `targetSeasonYear`) and returns the
  daily OU simulation price as a top-level `ou`: expected payoff, MC standard error, payoff
  and index statistics, the fitted `model`, and `varianceRatio` / `varianceRatioWithinBand`
  against the detrended normal. Fit window: the calendar years of the season window (at most
  100), starting after a year-crossing hindcast season. A fit shortfall is a 422. Every
  existing response gains `"ou": null`; other fields unchanged.
- pricer (spec 007): daily temperature simulation (library). `OuModelFit.fit` fits a seasonal
  mean (intercept, trend, two harmonics; Householder QR least squares), a daily AR(1) /
  Ornstein–Uhlenbeck coefficient on consecutive-day pairs and one σ per calendar month, with
  diagnostics (`OuFitDiagnostics`). `OuSimulation.price` prices an `HddContract` for a target
  season by seeded Monte Carlo (`L64X128MixRandom`, stationary start, 1..1,000,000 paths) and
  returns `OuSimulationResult`: expected payoff, MC standard error, payoff sd / min / max, index
  mean, sd and 5/50/95% quantiles. New `DailyTemps.find(LocalDate)` and
  `SettlementIndex.indexHddDegC(HddContract, List<DailyTemp>)`; the existing `DailyTemps`
  overload delegates to it (results unchanged). No new dependency.
- pricer (spec 006): REST endpoint (Spring Boot 4.1.3, localhost only). `POST /price` returns
  burn, normal and (with `targetSeasonYear`) detrended burn and normal prices in one call;
  `GET /health`. Strict JSON; errors are `{error, message}` with 400 / 404 / 422 / 500.
  `ParquetTemperatureLoader` throws `CityFileNotFoundException` (a `TemperatureDataException`)
  for a missing file. Run with `cd pricer && ./gradlew bootRun`.
- pricer (spec 005): index-distribution pricing. `IndexDistributionAnalysis.run` /
  `runDetrended` fit a normal to the seasonal settlement index values (sample σ, n − 1) and
  price by closed-form expected payoff (`IndexDistributionPricing`), for call, put and swap
  with or without a cap. In-house normal CDF (Cody erfc); no new dependency.

### Changed
- pricer (spec 006 amendment C): `POST /price` prices only cities with a settlement currency in
  the new `pricer.settlement-currency.<city>` property (default `london=GBP`); any other city is
  a 404 `city_not_found` naming the configured cities, checked after the look-ahead guard and
  before any file is read (so invalid names now get their 404 here). Only `GBP` is accepted; a
  different value or a key that is not a lower-case city name fails at startup. New response
  fields: `currency`; `detrended.slopeTStat` / `slopeSignificant` (|t| ≥ 2, a rule of thumb);
  `normal.seasonCount` / `indexSkewness` (also under `detrended.normal`). Library:
  `DetrendedBurnResult.slopeTStat()` / `slopeSignificant()`,
  `IndexDistributionResult.seasonCount()` / `indexSkewness()`. Prices unchanged.
- **Breaking** — pricer (spec 006 amendment B): `POST /price` renames `burn.priceGbp` and
  `normal.priceGbp` (also under `detrended`) to `expectedPayoffGbp`. Both are undiscounted
  expected payoffs with no risk loading, not quotable prices. No alias for the old name;
  library names (`BurnResult.burnPriceGbp`) unchanged.
- pricer (spec 006 amendment A): `POST /price` rejects a `targetSeasonYear` inside
  `firstSeasonYear..lastSeasonYear` with 400 `invalid_request` (look-ahead: the priced season
  fed its own trend fit and burn). Checked before the data are loaded. A target before the
  window is still allowed; the library is unchanged.
- pricer (spec 001 amendment B, ADR 0005): `ParquetTemperatureLoader` requires the file
  metadata `tmax_window_start_utc_h` / `tmin_window_start_utc_h` (canonical integers in
  −23..23, at most 24 h apart; same rules as `publish`). A file without them, e.g. built on
  the old 00–24 UTC day, used to load and price London about 4 HDD/month too high; it is now
  a `TemperatureDataException` (API 422) naming the key, the value (cut to 40 characters)
  and the file. `DailyTemp`/`DailyTemps`/`HddIndex` Javadoc: dates are settlement days
  under the station's observation windows, not UTC calendar days.
- pricer (spec 001 amendment A): `ParquetTemperatureLoader` rejects finite `tmax_c` /
  `tmin_c` outside −90..60 °C (inclusive), naming the date, column, value and file. A file
  left in kelvin used to load and give a silent HDD index of 0. Non-finite values keep
  their own error; the range check runs before the `tmin_c > tmax_c` check.
- data-prep (spec 002 amendment B, ADR 0005): daily Tmax/Tmin follow each station's
  observation windows, two required whole-hour UTC offsets in `stations.toml` (London
  9 / −15, i.e. 09–09 UTC; was the UTC day 00–00 for every station). Processed files
  record the offsets and `tmin_tmax_adjusted_days`; `publish` requires the offsets.
  Whole-day edge-day files `era5_<city>_<YYYYMMDD>.nc` replace the one-step
  `…0101T00.nc` file. With touching windows, a day with Tmin > Tmax gets both set to the
  midpoint. London monthly HDD drops by about 4 on average; reprocess and republish.
- data-prep: every raw year file is now checked for completeness at download, so a
  range ending in the current, unfinished year fails with the first missing hour.

### Added
- Multi-year downloads (spec 002 amendment A): up to 3 consecutive missing years per
  Copernicus request (`--years-per-request`, default 3), split into complete year files;
  incomplete years reported, complete years kept. London 1991–2024 drops from ~36 to ~14
  requests.
- Detrended burn analysis (spec 004): `DetrendedBurnAnalysis` → `DetrendedBurnResult`
  (OLS trend of season mean temperature, daily Tmax/Tmin shifted to a target season,
  settlement and payoffs recomputed; slope, slope standard error, per-season mean and
  shift). At least 10 seasons.
- HDD contract payoffs and burn analysis (spec 003): `HddContract` (call/put/swap, whole
  calendar months, strike, tick, cap, opt-in half-up daily HDD rounding in exact decimal,
  ADR 0004), `SettlementIndex`, `HddPayoff`, `BurnAnalysis` → `BurnResult` (per-season
  outcomes, burn price, sample std dev, standard error, min/max, mean index).
- data-prep (spec 002): `python -m dataprep {download,process,publish,build}` turns ERA5
  `mx2t`/`mn2t` into daily Tmax/Tmin at the settlement station (ADR 0002, 0003), writes
  `data/processed/<city>.parquet` and publishes a validated copy to `data/pricer/`.
  Station registry `data-prep/stations.toml` (London Heathrow).
- HDD index engine (spec 001): `HddIndex.dailyHddDegC` and `cumulativeHddDegC` (inclusive
  UTC period, default base 18 °C), `DailyTemp`/`DailyTemps` with validation.
- `ParquetTemperatureLoader` reading `<processedDir>/<city>.parquet` via Hardwood
  (ADR 0001); float32 temperatures widened exactly.
- Gradle build for `pricer/` (Java 21, JUnit, Spotless).
