# 006 — REST price endpoint

_Status: approved by the owner 2026-11-22; implemented._

## Why
The pricer is a Java library today: pricing a contract means writing code. A local HTTP
endpoint lets a user (or a spreadsheet or script) send contract terms and get the burn,
detrended burn and normal-model prices back in one call, as AGENTS.md already describes
(`./gradlew bootRun` → `POST http://localhost:8080/price`).

## Scope
In:
- `POST /price` with a JSON contract and season range. The response holds every method
  that applies:
  - always: burn (spec 003) and the normal model (spec 005);
  - only when `targetSeasonYear` is given: detrended burn (spec 004) and the detrended
    normal model.
- `GET /health` returns `{"status":"ok"}`.
- The data folder is configurable and defaults to `data/pricer`. The city file is read on
  each request (a 12,000-row file loads in milliseconds), so a republished file is picked
  up without a restart.
- Errors return JSON `{"error": "<code>", "message": "<text>"}` with the status codes in
  the table below. The message is the library's own (it names the field, date or path).
- Package `...api` is a REST layer only: it maps JSON to `HddContract`, calls the existing
  analyses and maps the results back. No pricing logic lives in it.

Out (later specs):
- Authentication, HTTPS, deployment, rate limiting. The server listens on localhost only.
- CDD, collars, strips, discounting, OU simulation.
- Caching loaded files; a web UI.

## Inputs & outputs
Request:

```json
{
  "city": "london",
  "type": "CALL",
  "firstMonth": "2001-01",
  "lastMonth": "2001-01",
  "strikeHddDegC": 400.0,
  "tickGbpPerDegC": 20.0,
  "capGbp": null,
  "dailyHddDecimals": 1,
  "baseC": 18.0,
  "firstSeasonYear": 1992,
  "lastSeasonYear": 2001,
  "targetSeasonYear": null
}
```

- **Optional fields:** `capGbp` (null means uncapped), `dailyHddDecimals` (null means full
  precision), `baseC` (default 18.0) and `targetSeasonYear` (null means no detrended
  results).
- **Unknown fields** are rejected, so a typo such as `strikeHdd` is not silently ignored.

Response (200):

```json
{
  "city": "london",
  "seasons": [{"seasonYear": 1992, "indexHddDegC": 435.8, "payoffGbp": 716.0}, "..."],
  "burn": {"expectedPayoffGbp": 436.0, "stdErrorGbp": 178.10, "payoffStdDevGbp": 563.21,
           "minPayoffGbp": 0.0, "maxPayoffGbp": 1732.0, "meanIndexHddDegC": 414.3},
  "normal": {"expectedPayoffGbp": 456.17, "meanIndexHddDegC": 414.3, "sdIndexHddDegC": 36.4},
  "detrended": null
}
```

When `targetSeasonYear` is given, `detrended` holds:
- `targetSeasonYear`;
- `slopeDegCPerYear` and `slopeStdErrDegCPerYear`;
- the shifted `seasons`, each also with `seasonMeanTempC` and `shiftDegC`;
- `burn` (same fields as above);
- `normal` (same fields as above).

Errors:

| Status | `error` | When |
| --- | --- | --- |
| 400 | `invalid_request` | Malformed JSON, a missing or unknown field, a wrong type, or an invalid term (e.g. negative tick, `lastMonth` before `firstMonth`, a season range below the minimum). |
| 404 | `city_not_found` | The city name is invalid or `<data>/<city>.parquet` does not exist. |
| 422 | `data_error` | The file is unreadable or invalid, or a season has a missing day (the message names the season and date). |
| 404 / 405 / 415 | `not_found` / `method_not_allowed` / `unsupported_media_type` | Unknown route, wrong HTTP method or wrong content type (Spring's own status, kept; not turned into 500). |
| 500 | `internal_error` | Anything else. Logged; no stack trace in the response. |

**Worked example:** a test-written file has five January seasons with indices 360, 400,
400, 400 and 440. A call with K = 400 and a £20 tick, full precision, seasons 2001..2005
gives:
- payoffs 0, 0, 0, 0 and 800, so **burn = £160.00**;
- **normal = £225.675833** (μ = 400, σ = 28.284271, as in spec 005).

## Acceptance criteria
- [x] Given the worked-example file and request, when `POST /price` is called, then the response is 200 with burn **160.0**, normal **225.675833** (tolerance 1e-6), μ = 400, σ = 28.284271, five seasons in year order, and `detrended` null.
- [x] Given `targetSeasonYear` and at least 10 seasons, then `detrended` equals `DetrendedBurnAnalysis.run` and `IndexDistributionAnalysis.runDetrended` on the same input (slope, its standard error, shifted seasons, both prices).
- [x] Given `targetSeasonYear` with fewer than 10 seasons, then 400 `invalid_request`, with a message naming the minimum.
- [x] Given fewer than 5 seasons (the normal model's minimum, spec 005; `normal` is always computed), then 400 `invalid_request`, with a message naming the minimum.
- [x] Given an unknown route, a wrong method (e.g. `GET /price`) or a non-JSON content type, then 404 / 405 / 415 with the `{error, message}` body.
- [x] Given each priced field (`strikeHddDegC`, `tickGbpPerDegC`, `capGbp`, `baseC`, `dailyHddDecimals`, months, season years), the API result equals the library result for the same terms. This holds for call, put and swap, with and without a cap.
- [x] Given malformed JSON, a missing required field, an unknown field, a wrong type or an invalid term, then 400 `invalid_request`, with a message naming the field.
- [x] Given an unknown city (`paris`, with no file) or an invalid name (`../x`), then 404 `city_not_found`. No path outside the data folder is ever read.
- [x] Given a file with a missing day inside a season, then 422 `data_error`, with a message naming the season and date. Given a file outside the range limits (spec 001 amendment A), then 422.
- [x] Given an unexpected exception, then 500 `internal_error`, with no stack trace or file system details in the body.
- [x] Given `GET /health`, then 200 `{"status":"ok"}`.
- [x] Given the data folder is set by configuration (e.g. `pricer.data-dir`), then files are read from it. The default is `data/pricer` relative to the repo root (`bootRun` runs from the repo root).
- [x] Given a republished file, then the next request uses it without a restart.
- [x] The server binds to `127.0.0.1` only.
- [x] README shows how to start the server and a `curl` example. Every public class has Javadoc. The `api` package holds no pricing logic.

## Decisions (approved 2026-11-22)
1. **Framework: Spring Boot (web starter)**, as AGENTS.md already names `bootRun`. It brings
   JSON mapping, validation, error handling and `MockMvc` tests. The new dependency is
   justified in the PR.
2. **One call returns every method that applies** (burn and normal always; detrended burn
   and detrended normal when `targetSeasonYear` is given). There is no `method` field.
3. **Season range always explicit** (`firstSeasonYear` / `lastSeasonYear` required), to
   keep back-tests free of look-ahead.

4. **Planner findings (owner OK 2026-11-22):**
   - The loader throws the same exception type for a missing file and for bad data, so a
     small library change adds `CityFileNotFoundException extends TemperatureDataException`
     (missing file only), mapped to 404. An invalid city name (the loader's
     `IllegalArgumentException`) is also mapped to 404, but only around the load call.
   - `bootRun` runs from the repo root, so the default `data/pricer` is the same folder as
     data-prep's.
   - Detrended seasons also carry `seasonMeanTempC` and `shiftDegC`.
   - Spring's own 404 / 405 / 415 keep their status, with the JSON error body.
   - `/price` needs at least 5 seasons because `normal` is always computed; documented.
   - Test helper `ParquetFixtures` becomes public so API tests can write Parquet files
     (visibility only).

5. **Review follow-ups (owner OK 2026-11-22):** enums and text fields reject numbers and
   booleans (Jackson read `"type": 1` as the enum index, i.e. PUT); Spring's 405 / 415 keep their
   `Allow` / `Accept` headers; 406 maps to `not_acceptable`; an out-of-range number names its field;
   library argument errors become 400 only around the contract and analysis calls (any other
   `IllegalArgumentException` is a 500).

## Open questions
None.

## Amendment A — look-ahead guard (approved 2026-11-25)

### Why
`POST /price` accepts a `targetSeasonYear` inside `firstSeasonYear..lastSeasonYear`; the
priced season then feeds both the trend fit and the burn. In a back-test that is
look-ahead: the realised outcome enters its own price. The README only advised against it.
Raised by quant-reviewer and met-reviewer in the spec 006 re-review (2026-11-24). Decision 3
already keeps the season range explicit "to keep back-tests free of look-ahead"; this makes
the API enforce it.

### Scope
In:
- `POST /price` rejects `firstSeasonYear ≤ targetSeasonYear ≤ lastSeasonYear` with 400
  `invalid_request`; the message names `targetSeasonYear`, the window and "look-ahead".
- Checked with the other request checks, before the data is loaded (so an unknown city or
  fewer than 10 seasons with an in-window target still gives this 400).
- A target before the window (`< firstSeasonYear`) stays allowed: no leakage of the priced
  season's own outcome, but it is a hindcast (trend fitted on later seasons), not a
  walk-forward back-test (clarified after quant review, 2026-11-25).

Out:
- The library (`DetrendedBurnAnalysis`, `IndexDistributionAnalysis.runDetrended`) is
  unchanged; the rule lives in the API only.
- A far-future target limit; flagging an insignificant trend.

### Acceptance criteria
- [x] Given seasons 2001–2010 and target 2011, when priced, then 200 with `detrended` (unchanged).
- [x] Given target 2010 (= last), 2001 (= first) or 2005 (inside), then 400 `invalid_request` naming `targetSeasonYear`, 2001, 2010 and "look-ahead".
- [x] Given target 2000 (before the window), then 200 with `detrended`.
- [x] Given an unknown city and an in-window target, then 400, not 404.
- [x] Given 5 seasons and an in-window target, then the look-ahead 400, not the 10-season 400.
- [x] Given no `targetSeasonYear`, then behaviour unchanged.
- [x] All other Java tests green; README (look-ahead paragraph becomes a rule), CHANGELOG, PROGRESS and the development log updated.

### Decision
Owner OK 2026-11-25: reject (400), not warn: a warning is easy to ignore, and target = last
("detrend to the latest season") is no longer allowed via the API (use `lastSeasonYear + 1`);
a target before the window stays allowed; the existing row in
`PriceEndpointPricingTest.ac2_targetSeasonYear_variousTerms_detrendedEqualsLibrary` with
seasons 2001–2010 and target 2001 changes its target to 2000 (input only; assertion unchanged).
Planner findings (owner OK 2026-11-25): guard in `PriceService.price()` after the season
years are required, before `load()`; order: contract terms → season years present →
look-ahead → load (404/422) → library (first > last, 5/10-season minimums). With
`first > last` the window is empty, so the guard is silent and the library's 400 follows
the load as today. The message suggests `lastSeasonYear + 1` (computed in `long`).

## Amendment B — `priceGbp` renamed `expectedPayoffGbp` (approved 2026-11-26)

### Why
The response calls both the burn and the normal result `priceGbp`, but neither is a quotable
price: both are undiscounted expected payoffs with no risk loading, and the README has to
warn about it. Raised by quant-reviewer in the spec 006 re-review (2026-11-24). The library
already uses the honest name (`IndexDistributionPricing.expectedPayoffGbp`,
`IndexDistributionResult.expectedPayoffGbp()`); the JSON follows it.

### Scope
In:
- `burn.priceGbp` → `burn.expectedPayoffGbp` and `normal.priceGbp` →
  `normal.expectedPayoffGbp`, everywhere they appear (also inside `detrended.burn` and
  `detrended.normal`), via `BurnDto` and `NormalDto`.
- Clean break, no alias for the old name: the API is localhost-only, has no outside clients
  and no version yet. CHANGELOG marks it **breaking**.
- README and this spec's example response and wording updated.

Out:
- Library names unchanged: `BurnResult.burnPriceGbp` stays ("burn price" is the market term
  for the historical mean payoff).
- Other response fields unchanged (`stdErrorGbp`, `payoffStdDevGbp`, `minPayoffGbp`,
  `maxPayoffGbp`, season `payoffGbp`).
- Normal-fit diagnostics; flagging an insignificant trend.

### Acceptance criteria
- [x] Given any valid request, the response has `burn.expectedPayoffGbp` and `normal.expectedPayoffGbp` with the values the old fields had, and no `priceGbp` key anywhere.
- [x] Given a `targetSeasonYear`, `detrended.burn.expectedPayoffGbp` and `detrended.normal.expectedPayoffGbp` are present, values unchanged.
- [x] Library API and library tests unchanged.
- [x] All other Java tests green; README, this spec (example response), CHANGELOG (breaking), PROGRESS and the development log updated.

### Decision
Owner OK 2026-11-26: JSON only, clean break (no alias); `BurnResult.burnPriceGbp` keeps its
name. API tests that read `priceGbp` (`ApiTestSupport`, `PriceEndpointPricingTest`) switch to
`expectedPayoffGbp` with unchanged expected values, plus an assertion that no `priceGbp` key
remains (renames, not weakening; owner OK).
Planner findings (`PLAN: READY`, owner OK 2026-11-26): only `BurnDto` and `NormalDto` change
(`PriceService` builds them by position); Javadoc wording "price" → "expected payoff" in
`PriceResponse` and `DetrendedDto`. Tests: `ApiTestSupport.assertBurn`/`assertNormal` and the
nine `priceGbp` keys in `PriceEndpointPricingTest` switch name, values unchanged; a new
recursive `assertNoFieldAnywhere` proves no `priceGbp` key remains. Reviewers: code + quant.

## Amendment C — settlement currency, trend significance, normal-fit diagnostics (approved 2026-11-26)

### Why
Three quant-review findings (spec 006 re-review, 2026-11-24) that make the real London results
readable once 1991–2023 is published:
- Every amount is labelled GBP, but only London settles in GBP; a € city with a file would be
  priced and reported as £.
- With 10–30 seasons the fitted trend is often noise (London Jan: −0.077 ± 0.134 °C/yr), yet the
  detrended prices look as firm as the plain ones.
- The normal price assumes a symmetric index; shoulder-month indices can be skewed, and the
  response gives no way to see it.

### Scope
In:
- **Currency.** New property `pricer.settlement-currency.<city>=<ISO code>`; the default
  configuration has `london=GBP`. A city not in the map → 404 `city_not_found`, message names the
  city and the configured cities. Checked after the look-ahead guard and before `load()`, so an
  unconfigured city never reads a file. Response gains top-level `"currency": "GBP"`.
  Only `GBP` is accepted as a value for now (amount fields are named `…Gbp`); any other value fails
  at startup naming the city. A € city needs a later amendment that renames the amount fields.
- **Trend significance (library + API).** `DetrendedBurnResult.slopeTStat()` = slope / its
  standard error, as `OptionalDouble`, empty when the standard error is 0;
  `slopeSignificant()` = |t| ≥ `SIGNIFICANT_T_STAT` (2.0); when the standard error is 0,
  significant iff the slope ≠ 0. JSON: `detrended.slopeTStat` (number or null) and
  `detrended.slopeSignificant` (boolean).
- **Normal-fit diagnostics (library + API).** `IndexDistributionResult.seasonCount()` and
  `indexSkewness()`: adjusted Fisher–Pearson sample skewness
  G1 = √(n(n−1)) / (n−2) · m3 / m2^{3/2}, with m_k = (1/n) Σ (x − x̄)^k over the settlement index
  values the normal was fitted to (shifted values for the detrended normal); `OptionalDouble`,
  empty when m2 = 0. JSON: `normal.seasonCount`, `normal.indexSkewness` (number or null), also
  under `detrended.normal`.

Out:
- Non-GBP settlement, amount-field renames, a Java station registry (valid-but-wrong-city files).
- Changing any price; a different significance test (t-distribution critical values); kernel
  density or other skew-aware pricing.

### Acceptance criteria
- [x] Given the default configuration and city `london`, then 200 and `"currency": "GBP"`; prices unchanged.
- [x] Given a city with a valid file but not in `pricer.settlement-currency`, then 404 `city_not_found` naming the city and the configured cities, and the file is not read.
- [x] Given an unconfigured city with an in-window target, then 400 look-ahead (amendment A order kept); given an unknown city with no file, still 404.
- [x] Given `pricer.settlement-currency.<city>` set to anything but `GBP` (e.g. `EUR`, `gbp`), then the application fails to start with a message naming the city and the value.
- [x] Given a detrended run, then `slopeTStat` = slope / standard error (tolerance 1e-12) and `slopeSignificant` is true iff |t| ≥ 2; at |t| exactly 2 it is true.
- [x] Given a perfectly linear trend (standard error 0, or ≤ 1e-12·|slope| from rounding), then `slopeTStat` is empty/null and `slopeSignificant` is true; given slope 0 and standard error 0, false.
- [x] Given index values {0, 0, 0, 0, 10}, then `indexSkewness` = √5 (2.2360680, tolerance 1e-9) and `seasonCount` = 5; given a symmetric set, 0 (tolerance 1e-12); given σ = 0, empty/null.
- [x] Given `targetSeasonYear`, then `detrended.normal` carries `seasonCount` and `indexSkewness` computed on the shifted values.
- [x] Existing prices, statuses and messages unchanged except the new 404 for unconfigured cities; existing API test classes only add their fixture cities to the currency map (setup change, owner OK).
- [x] All tests green; README ("How to read the numbers": currency, t-stat, skewness), CHANGELOG, PROGRESS and the development log updated.

### Decision
Owner OK 2026-11-26: configured currency map (only `GBP` for now), boolean + t-stat, n and
skewness. Planner findings (`PLAN: READY`, owner OK 2026-11-26):
- `PricerProperties` gets `Map<String,String> settlementCurrency` (empty when absent);
  `london=GBP` lives in `application.properties`; test classes add their fixture cities via
  `@DynamicPropertySource` (entries merge). Startup fails on a value other than exactly `GBP`
  (names city and value) and on a key not matching `[a-z0-9_-]+` (names the key; owner OK).
  Keys should be written in lower case (relaxed binding may normalise them).
- `PriceService(TemperatureSource, PricerProperties)`; currency check after `rejectLookAhead`,
  before `load()`; message lists the configured cities sorted. Invalid names (`../x`) now get
  their 404 from this check; the loader's own tests still cover its name check.
- `slopeTStat()` empty when the standard error is 0 or NaN; `indexSkewness()` empty when
  m2 = 0 or n < 3. Both are derived methods; record constructors unchanged.
- Existing tests: fixture cities added to the map (PriceEndpointPricingTest,
  PriceEndpointErrorsTest), `PriceServiceTest` passes the properties, and the three exact
  field-set assertions gain the new names; nothing removed (owner OK).
- Known answers: six seasons with means 9.0, 9.75, 8.0, 11.25, 10.75, 11.25 → slope 0.5,
  SE 0.25, t = 2 exactly; five seasons 9.5, 8.5, 10.0, 11.5, 10.5 → t = √3; skewness of
  {0,0,0,0,10} = √5. Reviewers: code + quant.
- Review round 1 (code BLOCKED, quant SHOULD, owner-approved plan): `indexSkewness()` is empty
  when all index values are exactly equal (the fit's sd = 0 rule), not on `m2 == 0.0`, which
  `sum / n` rounding misses (456.1 × 9 gave G1 = 1.21). A slope standard error ≤ 1e-12·|slope| is
  rounding noise around an exact trend: `slopeTStat` empty, significant iff slope ≠ 0 (decimal
  means 10.1 + 0.1k gave t = 7e14). With fewer than 3 seasons (standard error NaN) the trend is
  not significant (quant: two points are no evidence). No configured city → message says
  "(none)".

## Amendment D — OU daily-simulation price (approved 2026-11-29)

### Why
Spec 007 added the daily seasonal Ornstein–Uhlenbeck model as a library. It uses every day of the
history (not one number per season) and gives a full index distribution, but pricing with it
still means writing Java. This amendment adds it to `POST /price`, next to burn and normal. The
spec 007 quant review asked for one check before the OU price is shown beside the others: daily
AR(1) models often understate the season index variance, so the response compares the simulated
variance with the historical one.

### Scope
In:
- **Request:** optional object `"ou": {"paths": 100000, "seed": 42}`; null or absent means no
  OU result.
  - `seed` is required (AGENTS.md: explicit seed); `paths` defaults to 100,000 (spec 007
    decision 2) and must be in 2..`MAX_API_PATHS` (one path has no standard error; decision 10).
  - `ou` needs `targetSeasonYear` (the simulation prices a target season); without it → 400
    naming `ou` and `targetSeasonYear`. The amendment A look-ahead rule therefore applies.
  - Unknown fields inside `ou` are rejected, as at the top level.
- **Fit window:** `firstSeasonYear-01-01 .. lastSeasonYear-12-31`, every day of those calendar
  years that has data (gaps skipped, as in spec 007). With the look-ahead rule the target
  season starts after the window ends (or is a hindcast before it, as amendment A allows). A
  hindcast season crossing the year end with target `firstSeasonYear − 1` ends inside the
  calendar window, so the window then starts the day after its accrual end (decision 9); the
  fit never sees the priced season. For a season crossing the year end (Nov–Mar), the
  window stops at 31 Dec of `lastSeasonYear`, so it leaves out that season's Jan–Mar days,
  which burn uses. That is a few months less data and never a leak.
- **Window cap:** a window longer than 100 calendar years → 400 naming the window (bounds the
  fit's day loop, spec 007 review NIT).
- **Response:** top-level `ou` (null when not requested):
  - `targetSeasonYear`, `paths`, `seed`, `accrualDays`;
  - `expectedPayoffGbp`, `stdErrorGbp`, `payoffStdDevGbp`, `minPayoffGbp`, `maxPayoffGbp`;
  - `meanIndexHddDegC`, `sdIndexHddDegC`, `indexQ05HddDegC`, `indexQ50HddDegC`,
    `indexQ95HddDegC`;
  - `model`: `fitFirstDay`, `fitLastDay`, `dayCount`, `pairCount`, `ar1Phi`,
    `meanReversionPerDay` (null if φ ≤ 0), `trendDegCPerYear`, `monthlySigmaC` (12 numbers,
    January first), `residualLag1Autocorrelation` (null when empty);
  - `varianceRatio` = `sdIndexHddDegC²` / `detrended.normal.sdIndexHddDegC²`: simulated over
    historical (detrended, same target) index variance; null when the historical sd is 0;
  - `varianceRatioWithinBand`: true iff 0.8 ≤ ratio ≤ 1.2; false when the ratio is null. With
    10–30 seasons the historical variance is itself uncertain (about ±45% at 10 seasons), so
    the README calls this a rough flag, not a test.
- **Errors:**
  - Too few days or residuals for the fit (spec 007's 1095 days, 20 per month) → 422
    `data_error`, the library's message (it names the shortfall).
  - `paths` out of range, a missing `seed`, or `ou` without a target → 400 `invalid_request`
    naming the field.
- Order of checks: see decision 5 (OU request checks right after the look-ahead check, before
  the currency check and the load; the fit after the library minimums).

Out:
- Library changes to the model (spec 007 amendment A: continuous season phase, per-month mean
  diagnostic, trend standard error).
- Conditional (in-period) start, parameter uncertainty, risk loading, discounting.
- An OU result without `targetSeasonYear`; a user-chosen fit window.

### Acceptance criteria
- [x] Given a request without `ou`, then the response is unchanged apart from `"ou": null`.
- [x] Given seasons 2001–2010, target 2011 and `ou` {paths 2000, seed 7} on a test-written file, then `ou` equals `OuModelFit.fit` on 2001-01-01..2010-12-31 plus `OuSimulation.price(model, contract, 2011, 2000, 7)` on the same contract: every field bit-identical, `model` fields included.
- [x] Given a noise-free file (T = 12 °C every day, 2001–2010) and a January call K 100, tick £20, then `ou.meanIndexHddDegC` = 186.0, `ou.expectedPayoffGbp` = 1720.0, `sdIndexHddDegC` = 0 (tolerance 1e-9), `ar1Phi` = 0, and `varianceRatio` null with `varianceRatioWithinBand` false (historical sd 0).
- [x] Given a known simulated and historical sd, then `varianceRatio` = (sd_sim / sd_hist)² (tolerance 1e-12), and the band flag is true at exactly 0.8 and 1.2 and false just outside.
- [x] Given `ou` without `seed`, with `paths` 0, 1 or `MAX_API_PATHS` + 1, with an unknown field inside `ou`, or without `targetSeasonYear`, then 400 `invalid_request` naming the field; checked before the file is read (an unknown city still gives this 400).
- [x] Given `ou` with `paths` absent, then 100,000 paths are run and reported.
- [x] Given an in-window target with `ou`, then the amendment A look-ahead 400.
- [x] Given a file with fewer than 1095 days in the fit window, or a month with fewer than 20 residuals, then 422 `data_error` with the library's message.
- [x] Given a window longer than 100 years, then 400 naming `firstSeasonYear` and `lastSeasonYear`.
- [x] Given the same request twice, then identical `ou` results (same seed).
- [x] Existing prices, statuses and messages unchanged; existing API tests change only where an exact field-set assertion gains `ou` (owner OK needed).
- [x] All tests green; README ("How to read the numbers": OU price, MC standard error, variance ratio, in-sample caution), CHANGELOG, PROGRESS and the development log updated.

### Decision
Owner OK 2026-11-29, all recommendations:
1. `MAX_API_PATHS` = 200,000 (about 12 s per request with 1-dp rounding over a 90-day season);
   the library keeps its 1,000,000 cap.
2. Request shape: a nested `ou` object (`paths`, `seed`).
3. Fit window: calendar years `firstSeasonYear-01-01 .. lastSeasonYear-12-31`.
4. Variance band 0.8–1.2 (a rough flag, not a test).

Planner findings (owner OK 2026-11-29):
5. Check order: terms → season years → look-ahead → **OU request checks** → currency → load
   → library minimums → fit → simulate. The Scope line above put the OU checks after the
   currency check, which would give an unconfigured city a 404 before the OU 400 and break the
   "unknown city still gives this 400" criterion; this order replaces it.
6. A fit `IllegalArgumentException` (too few days or residuals) is rethrown as
   `TemperatureDataException` with the library's message, so the existing handler maps it to
   422 `data_error`; no new handler.
7. The variance ratio is a diagnostic, not a price: it lives in a package-private
   `api/OuVarianceRatio` (`ratio(simSd, histSd)` = (sim / hist)², null when hist is 0;
   `withinBand(Double)`). The `model` library is unchanged.
8. Approved edits to existing tests: `PriceEndpointPricingTest` and
   `PriceEndpointDiagnosticsTest` add `"ou"` to the exact top-level field set;
   `PriceServiceTest` adds a trailing `null` (the new `ou` component) to two `PriceRequest`
   constructions. No assertion is weakened.

Review round 1 (owner OK 2026-11-29):
9. (Quant BLOCKER) Hindcast leak: for a season crossing the year end with target
   `firstSeasonYear − 1` (e.g. Nov 2000 – Mar 2001 against a window from 2001-01-01), the
   calendar window held the priced season's own Jan–Mar days. The fit now starts the day after
   the target season's accrual end whenever a hindcast season ends inside the window; the
   start is reported in `ou.model.fitFirstDay`.
10. (Quant SHOULD) `ou.paths` minimum is 2: one path reports a standard error of 0, which reads
   as an exact price. Owner OK to move `paths` 1 from the valid to the rejected test cases.
11. (Quant SHOULD) The ratio keeps `detrended.normal.sdIndexHddDegC` (the sd the normal price
   uses). That sd divides trend residuals by n − 1, so the ratio is biased up by about
   (n − 1)/(n − 2) (12.5% at 10 seasons, 3.6% at 30); the README says so.

## Amendment E — `POST /backtest` (approved 2026-12-02)

### Why
Spec 008 added the walk-forward backtest as a library, and its first London run showed that judging
methods needs many seasons: no single price can say whether OU is too low. Today that evidence needs
Java and a Gradle task (`runLondonBacktest`). This amendment serves it over HTTP, next to
`POST /price`, so a trader can score the five methods for any city and contract the API prices.
Spec 008 left this endpoint for a later spec 006 amendment.

### Scope
In:
- **`POST /backtest`**, JSON in and out, the same rules as `POST /price`: strict JSON, localhost
  only, errors through the same handler with the same `{error, message}` body.
- **Request**: the contract terms of `POST /price`, which are the same fields with the same
  defaults (`city`, `type`, `firstMonth`, `lastMonth`, `strikeHddDegC`, `tickGbpPerDegC`,
  `capGbp`, `dailyHddDecimals`, `baseC`), plus:
  - `firstSeasonYear`, the first training season;
  - `firstTargetSeasonYear` and `lastTargetSeasonYear`, the targets, inclusive;
  - optional `ou`: `{"paths": 20000, "seed": 42}`. Null or absent means the four season-based
    methods only.
    - `seed` is required. Target y uses `seed + y`, as in spec 008.
    - `paths` defaults to 20,000 (spec 008 decision 3) and must be in 2..200,000, as in
      `POST /price`.
    - **Budget:** `paths × number of targets` must be at most 500,000, which bounds the request
      time. London Nov–Mar with 23 targets × 20,000 paths takes about 30 s from the jar.
    - The OU fit window of the last target, `firstSeasonYear..lastTargetSeasonYear − 1`, may span
      at most 100 calendar years, as in amendment D.
- **Behaviour**: exactly `WalkForwardBacktest.run` (spec 008) on the city's data, with no new maths.
  - Each target is fitted on `firstSeasonYear..y − 1` only, with the inputs `POST /price` uses.
  - At least 10 training seasons are needed for the first target.
- **Response**:
  - `city`, `currency`, `firstSeasonYear`, `firstTargetSeasonYear`, `lastTargetSeasonYear`, and
    `ou` (`{paths, seed}` or null);
  - `summaries`, one object per method in the order BURN, NORMAL, DETRENDED_BURN,
    DETRENDED_NORMAL, OU (OU only when requested). Fields:
    - `method`, `targetCount`;
    - `payoffBiasGbp`, `payoffBiasStdErrorGbp`, `payoffRmseGbp`;
    - `indexBiasHddDegC`, `indexBiasStdErrorHddDegC`;
    - `insideCount`, `coverage90`, `meanCrpsHddDegC`;
    - `pairedCrpsDiffHddDegC`, `pairedCrpsDiffStdErrorHddDegC`.

    Signs: biases are forecast minus realised; the paired difference is the method's CRPS minus
    DETRENDED_NORMAL's (negative is better; DETRENDED_NORMAL's own row is 0 ± 0).

    Standard errors are null with a single target.
  - `targets`, one object per target season in order:
    - `seasonYear`, `realisedIndexHddDegC`, `realisedPayoffGbp`;
    - `forecasts`, one object per method in the same order: `method`, `expectedPayoffGbp`,
      `meanIndexHddDegC`, `sdIndexHddDegC`, `indexQ05HddDegC`, `indexQ95HddDegC`,
      `crpsHddDegC`, `inside90`.
- **Errors and order of checks**, mirroring `POST /price`:
  1. the request format: body, required fields, contract terms (400);
  2. the target range: first target after last target, or fewer than 10 training seasons (400,
     the library's message). This is checked before any data are read;
  3. the `ou` checks: seed, paths, budget, fit years (400, naming the field and values);
  4. the city's settlement currency (404);
  5. the load: invalid name or missing file (404);
  6. the run: a missing day in a training or target season, or an OU fit shortfall (422, the
     library's message naming the season and date).
- **Hexagonal** (ADR 0006):
  - a new inbound port `RunBacktestUseCase`, with its command and result;
  - `RunBacktestService` in `application.service`, plain Java, a `@Bean` in `config`, reusing the
    `TemperatureSource` port and the settlement-currency map;
  - a web `BacktestController` and `BacktestWebMapper`, with the DTO records in `adapter.in.web`.
  - The arguments are checked before the load with the library's own messages, through a small
    public addition to the library: `WalkForwardBacktest.checkArguments`, which `run` also calls,
    so there is one source of truth.

Out:
- Asynchronous jobs or streaming progress: the request is synchronous and bounded by the budget.
- A rolling window, PIT histograms, Diebold–Mariano tests (spec 008 Out).
- Caching results, and choosing a subset of methods.
- Changes to `POST /price`.

### Acceptance criteria
- [x] **Parity.** Given a test-written file (2001–2030), a Jan call K 400 and `firstSeasonYear` 2001,
  targets 2011–2014, with `ou` {paths 2000, seed 7}, then every number in the response equals
  `WalkForwardBacktest.run` with the same arguments, field by field. That covers summaries,
  targets and forecasts, and the standard errors and paired differences too. The same holds
  without `ou`, and OU is then absent from `summaries` and from every `forecasts` list.
- [x] **Shape.** Given a valid request, then the response has exactly the top-level, summary,
  target and forecast field sets listed above. Methods appear in the stated order, and
  `coverage90` equals `insideCount / targetCount`.
- [x] **Single target.** Given `firstTargetSeasonYear` = `lastTargetSeasonYear`, then every
  `…StdError…` field is null and the other fields are numbers.
- [x] **Defaults and budget.**
  - Given `ou` without `paths`, then 20,000 paths are run and reported.
  - Given 26 targets × 20,000 paths (520,000), then 400 naming `paths`, the target count and
    the 500,000 budget. Given 25 targets × 20,000 (500,000), then it runs.
- [x] **Errors, before the data are read.** Given an unknown city, each of these gives its 400,
  and the source is never read:
  - `firstTargetSeasonYear > lastTargetSeasonYear`;
  - 9 training seasons;
  - `ou` without `seed`;
  - `ou.paths` 1;
  - a budget overflow;
  - a fit window over 100 years;
  - an unknown field.
- [x] **Errors, after the load.** An unconfigured city gives 404; a configured city without a
  file gives 404 "no data for city: X"; a target season with a missing day gives 422, naming the
  season and the date.
- [x] **Reproducible.** The same request twice gives identical responses.
- [x] **London, recorded.** `POST /backtest` for London Jan K 400 (1991, targets 2001–2024, `ou`
  20,000 paths, seed 42) reproduces the spec 008 table in PROGRESS: OU mean CRPS 23.18, paired
  −2.35 ± 1.41, coverage 22/24. Checked manually and recorded in the PR.
- [x] **`POST /price` unchanged.** The spec 009b 17-case error matrix is byte-identical.
  `ArchitectureTest` passes, and its layout check also lists the new classes.
- [x] All tests green, spotless and javadoc clean. README ("Walk-forward backtest" gains an HTTP
  example), CHANGELOG, PROGRESS and DEVELOPMENT-LOG updated.

### Open questions
1. **Budget.** Recommended: `paths × targets ≤ 500,000`, about 25 s worst case on this laptop for
   Nov–Mar, and enough for both London runs at 20,000 paths. Alternative: cap `paths` only
   (2..200,000), which allows requests of several minutes.
2. **Per-method lists or maps.** Recommended: arrays of objects with a `method` field, which keeps
   the order explicit and the field sets testable. Alternative: objects keyed by method name
   (`"summaries": {"BURN": {...}}`).
3. **Argument pre-check.** Recommended: a small public `WalkForwardBacktest.checkArguments(...)`
   (library addition; `run` calls it), so the 400s come before the load with the library's
   own messages. Alternative: the service repeats the two checks and their messages.
4. **Per-target detail.** Recommended: always included (at most about 30 targets, a few kB).
   Alternative: an `includeTargets` flag.

### Decision
Owner OK 2026-12-02, all recommendations: budget `paths × targets ≤ 500,000`; per-method
arrays with a `method` field; a public `WalkForwardBacktest.checkArguments` that `run` calls;
per-target detail always included.

Planner findings (owner OK 2026-12-02, with the plan):
5. Format checks mirror `POST /price` exactly: the contract's required fields, then its terms,
   then the three season years (Scope step 1 listed required fields before terms).
6. The response's `ou` is its own DTO (`BacktestOuDto`), reporting the paths actually run.
7. Shared pieces instead of copies: `SettlementCurrencies` (application; services may not call
   each other, AP9) and `ContractTermsRequest`/`ContractTermsMapper` (web). The OU path range
   and fit cap are aliases of `PriceContractUseCase`'s constants.
8. Without `ou` there is no budget: the run is bounded by the city's data (a season without
   data stops it with a 422).

Implementation note: London Nov–Mar (23 targets × 20,000 paths) takes about 30 s from the jar
and about 64 s under `./gradlew bootRun`, whose JVM runs with `-XX:TieredStopAtLevel=1`;
the README says so.

## Amendment F — `GET /cities` (approved 2026-12-06)

### Why
A client has no way to find out which cities the API can price, or over which dates, short of
trial and error. A wrong city gives a 404, and a season outside the data gives a 422. The MCP
server (repository `weather-pricer-mcp-server`) needs this for its `list_cities` tool, so an agent
can pick a valid city and season window before calling `/price` or `/backtest`.

### Scope
In:
- **`GET /cities`**, JSON out, localhost only, errors through the same handler. Response:
  `{"cities": [ … ]}`, sorted by city name. One object per city configured in
  `pricer.settlement-currency`:
  - `city`, `currency`;
  - `dataAvailable`: true when the city's data loaded;
  - `firstDay`, `lastDay`: the first and last dates in the city's data (ISO), or null when not
    available;
  - `dayCount`: days with data, or null when not available. Gaps are possible: a range of N days
    with `dayCount` < N has gaps;
  - `unavailableReason`: null when available; `"no_data"` for a missing file or an invalid name;
    `"data_error"` for a file that fails the loader's checks. The message is not exposed: a
    client gets the detail by calling `/price`, which returns it as a 422.
- **One bad city does not fail the list.** Each city is loaded on its own. A missing or invalid
  file marks only that city unavailable. Any other exception is a 500, as everywhere else.
- **No configured city** → `{"cities": []}`, status 200.
- **Hexagonal** (ADR 0006):
  - a new inbound port `ListCitiesUseCase` with a result of domain records (`CityData`);
  - `ListCitiesService` in `application.service`, plain Java, a `@Bean` in `config`, reusing the
    `TemperatureSource` port and the settlement-currency map;
  - a web `CitiesController` and DTOs in `adapter.in.web`.
- **Library:** small public additions `DailyTemps.firstDay()` and `DailyTemps.lastDay()`. They
  throw `NoSuchElementException` on an empty series (as `SortedSet.first()` does). An empty
  series is possible: the loader loads a zero-row file as one (planner finding, owner OK).
  `/cities` reports such a city as unavailable with `"data_error"`.

Out:
- Caching. Every call loads every configured file. That is fine for a handful of cities and is
  noted in the README; add a cache when cities grow.
- Per-season completeness (which seasons are complete for a contract), station names, coordinates.
- Changes to `/price` or `/backtest`.

### Acceptance criteria
- [x] Given configured cities `london` (file 2001-01-01..2030-12-31, no gaps), `gappy` (the same
  without 2013-01-15) and `nofile` (no file), then `GET /cities` returns 200 with three objects in
  the order `gappy`, `london`, `nofile`:
  - `gappy`: `dayCount` 10,956 (one gap);
  - `london`: `dayCount` 10,957, with `firstDay` 2001-01-01 and `lastDay` 2030-12-31;
  - `nofile`: `dataAvailable` false, `unavailableReason` `"no_data"`, and null range and count.
- [x] Given a configured city whose file fails the loader's checks (for example Tmin > Tmax), then
  that city has `"data_error"` and the others are unaffected. The response contains no file path.
- [x] Given no configured city, then `{"cities": []}` with status 200.
- [x] **Exact field set** for the top level and each city object. Strict JSON: query parameters are
  ignored, and `POST /cities` gives 405 through the existing handler.
- [x] **Unit tests without Spring** for `ListCitiesService`, with a fake `TemperatureSource`:
  - available;
  - `CityNotFoundException` → `no_data`;
  - `TemperatureDataException` → `data_error`;
  - a `RuntimeException` propagates;
  - sorting;
  - the currency taken from the map.
- [x] **`DailyTemps.firstDay()`/`lastDay()` known answer:** days 2001-01-03, 2001-01-01 and
  2001-01-02 in any order give 2001-01-01 and 2001-01-03.
- [x] **`/price` and `/backtest` unchanged:** the 17-case matrix is byte-identical.
  `ArchitectureTest` passes, and its layout check lists the new classes.
- [x] All tests green, spotless and javadoc clean. README API section (with the cost note),
  CHANGELOG, PROGRESS and DEVELOPMENT-LOG updated.

### Open questions
1. **Load files to report ranges, or list configured cities only.** Recommended: load them. The
   date range is what the MCP agent needs to choose a valid window. The alternative is cheap,
   but returns names only.
2. **`unavailableReason` codes.** Recommended: two codes and no message, so no internals leak.
   The alternative is to include the loader's message, which names file paths and which the 422
   bodies already expose (an open NIT from the spec 006 review).
3. **Fail the whole list on a bad file, or mark that city only.** Recommended: mark only that
   city, so one broken file doesn't hide the others.

### Decision
Owner OK 2026-12-06, all recommendations: files are loaded to report each city's date range;
`unavailableReason` is one of two codes with no message; a bad file marks only that city. Consumer:
the `list_cities` tool of the private repository `weather-pricer-mcp-server`.

Planner finding (owner OK 2026-12-06): the Scope wrongly said an empty `DailyTemps` cannot exist;
the loader loads a zero-row file as an empty series, and existing tests pin that. Option (a) is
chosen: `firstDay()`/`lastDay()` throw on an empty series and `/cities` reports it as
`data_error`. No existing test changes. The error handler already maps `POST /cities` to 405
with an `Allow` header, so it needs no change.

Recorded 2026-12-06: `GET /cities` on the real data gives London 1991-01-01..2024-12-31, 12,419 days
(the full span, no gaps); a configured city without a file gives `no_data`; `POST /cities` is 405.
The `/price` 17-case matrix is byte-identical to the post-amendment-A baseline.
