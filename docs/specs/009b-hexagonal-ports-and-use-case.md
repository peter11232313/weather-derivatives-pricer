# 009b — Hexagonal ports, use case and configuration

## Why
Spec 009a moved the code into the hexagonal packages, but `adapter.in.web` still holds the
application service, the outbound port and the configuration. ADR 0006 lists 12 breaches of
`docs/architecture.md`. This spec fixes breaches 1–9 (10 and 11 stay deferred, and 12 was closed
by 009a), without changing any behaviour. It also gives the OU fit window a single home, shared by
the API and the backtest (DEVELOPMENT-LOG 5o.3).

## Scope
In:
- **Inbound port (`application.port.in`).**
  - `PriceContractUseCase`: `PriceContractResult price(PriceContractCommand command)` (AP1).
  - `PriceContractCommand` record, in domain terms (AP2):
    - city;
    - `HddContract`;
    - first and last season years;
    - `OptionalInt targetSeasonYear`;
    - `Optional<OuOptions> ou`, where `OuOptions(OptionalInt paths, OptionalLong seed)`.

    The seed stays optional in the command so the core can check it in today's order (below).
    "Monte Carlo takes an explicit seed" is a project rule (AGENTS.md), so the check belongs in
    the core.
  - `PriceContractResult` record, holding domain results and no DTOs (AP3):
    - city and currency;
    - the plain `IndexDistributionResult`, which carries the burn;
    - an optional detrended part (`DetrendedBurnResult` and the detrended `IndexDistributionResult`);
    - an optional OU part (`OuModel`, `OuSimulationResult`, the variance ratio and its band flag).
- **Outbound port (`application.port.out`).** `TemperatureSource`, moved from `adapter.in.web`.
  - Contract: `load(city)` returns the city's temperatures, or throws the domain
    `CityNotFoundException` for an invalid name or a missing file, and `TemperatureDataException`
    for bad data (D3, OUT6).
- **Application service (`application.service`).** `PriceContractService` implements
  `PriceContractUseCase`.
  - It takes `TemperatureSource` and the settlement-currency map as plain values (C2, AP6).
  - It has no Spring annotations; it is declared as a `@Bean` in `config` (C1). The application
    layer is therefore entirely framework-free.
  - It runs today's checks and library calls in today's order, with today's messages:
    1. look-ahead;
    2. `ou` without a target;
    3. missing `ou.seed`;
    4. `ou.paths` outside 2..200,000;
    5. OU fit window over 100 years;
    6. city not configured;
    7. load;
    8. the library runs, whose argument errors become 400.
  - The API limits move to the inbound port, `PriceContractUseCase` (owner, at planning: an alias
    in the web adapter pointing at the service would break A8): `DEFAULT_OU_PATHS` 100,000, the
    minimum and maximum paths, and `MAX_OU_FIT_YEARS` 100. `OuRequest` keeps its public
    constants as aliases, so their values stay visible to the web layer.
- **Domain additions (`domain.pricing`).**
  - `LookAheadGuard.reject(OptionalInt target, int first, int last)`. The rule and its message
    move out of the service unchanged (DM2).
  - `OuFitWindow.of(HddContract contract, int firstSeasonYear, int lastSeasonYear, int targetSeasonYear)`
    gives `firstDay` and `lastDay`:
    - the calendar years `first-01-01..last-12-31`;
    - trimmed to start the day after the target's accrual end when a hindcast season ends
      inside the window.

    Both `PriceContractService` and `WalkForwardBacktest` use it (the backtest passes
    `last = y − 1`), which ends the copy noted in 5o.3. The backtest's error message is unchanged.
  - `OuVarianceRatio` moves from `adapter.in.web`; its methods become public, and nothing else
    changes.
- **Exceptions (`domain.exception`).**
  - New abstract `PricerException extends RuntimeException` (E1).
  - `TemperatureDataException` now extends it.
  - `CityNotFoundException` and `InvalidRequestException` move here from `adapter.in.web`, keep
    their names and extend it.
  - `CityFileNotFoundException` stays inside `adapter.out.file`.
- **Outbound adapter (`adapter.out.file`).** New `ParquetTemperatureSource implements TemperatureSource`.
  - It wraps `ParquetTemperatureLoader` for a data folder.
  - It translates the loader's invalid-name `IllegalArgumentException` and
    `CityFileNotFoundException` into `CityNotFoundException("no data for city: <city>", cause)`.
    That translation is done in `PriceService` today (breach 1).
- **Web adapter (`adapter.in.web`).**
  - `PriceController` depends on `PriceContractUseCase` only (D4).
  - New package-private `PriceWebMapper`:
    - **request → command:** request-body and required-field checks, `HddContract` construction
      with its argument errors as 400, and the first and last season years;
    - **result → response:** all the DTO building now in `PriceService`, including the
      season-order check.
  - `PriceService` is removed: its parts go to the mapper, the service and the domain.
  - `ApiExceptionHandler` maps the moved exceptions exactly as today.
- **Configuration (`config`).**
  - `PricerProperties` moves here.
  - `TemperatureSourceConfig` becomes `PricingConfig`, which declares the `TemperatureSource`
    bean (`ParquetTemperatureSource` on `pricer.data-dir`) and the `PriceContractUseCase` bean.
  - `StrictJsonConfig` stays in `adapter.in.web`: it is web-adapter JSON configuration, as ADR
    0006's table says.
- **ArchitectureTest**, new rules, each with a breaking fixture as in 009a:
  - **A6, application framework-free:** `..application..` does not depend on
    `org.springframework..`, `jakarta..`, `com.fasterxml.jackson..` or `tools.jackson..`.
  - **A7, application depends only inward (D1):** `..application..` does not depend on
    `..adapter..` or `..config..`.
  - **A8, inbound adapters use inbound ports only (D4):** `..adapter.in..` does not depend on
    `..application.service..` or `..application.port.out..`.
  - **A9, adapters stay apart (D5, second half):** `..adapter.in..` does not depend on
    `..adapter.out..`.
  - **A10, adapters do not use config (D6):** `..adapter..` does not depend on `..config..`.
  - The layout check also asserts that `PriceService` and `TemperatureSourceConfig` no longer
    exist, and that `application.port.in`, `application.port.out`, `application.service` and
    `config` hold the classes listed above.
- **Docs:**
  - ADR 0006 (breaches 1–9 marked fixed, the naming decisions below, Migration done);
  - AGENTS.md Structure;
  - `java-style.md`, which drops the "until 009b" notes;
  - CHANGELOG, PROGRESS, DEVELOPMENT-LOG.

Out:
- Any change to an HTTP status, error body, message, JSON field or the order of checks.
- Bean Validation and `ProblemDetail` (ADR 0006 deviations 5–6).
- A shared port contract test (TS4); recorded for later.
- `POST /backtest`.

## Inputs & outputs
- The REST contract is unchanged, byte for byte. `POST /price` for London, Jan call K 400,
  1991–2023, target 2024, OU 20,000 paths, seed 42 returns the same 8,508 bytes as before.
- **Error matrix**, recorded before the change and compared after (status code plus body, byte
  for byte). One request each:
  1. empty body;
  2. malformed JSON;
  3. unknown field;
  4. missing `city`;
  5. negative strike;
  6. `firstSeasonYear` > `lastSeasonYear`;
  7. look-ahead target;
  8. `ou` without a target;
  9. `ou` without a seed;
  10. `ou.paths` 1;
  11. a 101-year fit window with `ou`;
  12. unconfigured city;
  13. invalid city name;
  14. a season with a missing day (2024 Nov–Mar needs March 2025).

  Added when the baseline was recorded (17 cases in all): 15, look-ahead plus a missing
  `ou.seed` (order of checks); 16, the OK price; 17, a configured city with no data file
  (`--pricer.settlement-currency.atlantis=GBP`), which reaches the adapter's translation over
  HTTP. Case 13 is rejected earlier, by the currency check.
- The library API is unchanged apart from these additions: `OuFitWindow`, `LookAheadGuard`, the
  public `OuVarianceRatio`, and `PricerException` as the new superclass of
  `TemperatureDataException`.

## Acceptance criteria
- [x] **Same behaviour, same answers.**
  - The error matrix and the 8,508-byte price response are identical before and after.
  - `runLondonBacktest` prints the same tables (Jan OU 23.18, paired −2.35 ± 1.41).
  - All existing endpoint tests (`PriceEndpoint*Test`, `AssertNoFieldAnywhereTest`) pass with only
    `import` changes.
- [x] **`OuFitWindow`, known answers.** For London's contracts with `first` 1991 and `last` 2023:
  - Jan call, target 2024 → 1991-01-01..2023-12-31;
  - Nov–Mar, target 2024 → 1991-01-01..2023-12-31;
  - Nov–Mar, target 1990 (accrual ends 1991-03-31, inside the window) → 1991-04-01..2023-12-31;
  - Jan call, target 1990 (accrual ends 1990-01-31, before the window) → 1991-01-01..2023-12-31.

  The backtest's per-target window for target y is the same as before: `first-01-01..(y−1)-12-31`.
- [x] **One fit window.** `WalkForwardBacktest` and `PriceContractService` both call `OuFitWindow`,
  and no other class builds an OU fit window. `PriceServiceBacktestTest`, the parity test, still
  passes.
- [x] **Adapter translates its errors.** Given `ParquetTemperatureSource` on a temporary folder,
  then:
  - an invalid name (`../x`) → `CityNotFoundException`, with the message `no data for city: ../x`
    and an `IllegalArgumentException` cause;
  - a missing file → `CityNotFoundException`, with a `CityFileNotFoundException` cause;
  - a corrupt file → `TemperatureDataException`, unchanged;
  - a good file → the same `DailyTemps` as `ParquetTemperatureLoader`.
- [x] **Order of checks kept.** A request that is both look-ahead and missing `ou.seed` reports the
  look-ahead. A request with invalid `ou` and an unconfigured city reports the `ou` error without
  reading the source, as today's `PriceServiceTest` cases show.
- [x] **Exceptions.** `TemperatureDataException`, `CityNotFoundException` and
  `InvalidRequestException` are `PricerException`s in `domain.exception`. `ApiExceptionHandler`
  gives each the same status and body as before (the error matrix).
- [x] **ArchitectureTest.**
  - A1–A10 pass on production classes, and each new rule (A6–A10) fails on its fixture, naming
    it.
  - The layout check passes. In particular, `adapter.in.web` holds no `PriceService`,
    `TemperatureSource`, `PricerProperties` or `TemperatureSourceConfig`, and the application
    layer has no Spring annotation.
- [x] **The core runs without Spring (TS1).** The use-case tests call `PriceContractService` with a
  fake `TemperatureSource` and no Spring context.
- [x] All tests green, spotless and javadoc clean. Javadoc on the new public types. ADR 0006,
  AGENTS.md, `java-style.md`, CHANGELOG, PROGRESS and DEVELOPMENT-LOG updated.

## Open questions
1. **Test changes need the owner's OK. Assertions do not change; the call path does.**
   - **Moves and imports:** `OuVarianceRatioTest` → `domain.pricing`; the config tests → `config`.
     Tests using the moved types change only their imports.
   - **`PriceServiceTest` and `PriceServiceBacktestTest`:** `new PriceService(source, props).price(request)`
     becomes a small test helper in `ApiTestSupport` that runs mapper → `PriceContractService` →
     mapper, the same path the controller runs. Test names, inputs and assertions stay as they are.
   - **`SettlementCurrencyConfigTest`:** its `@Import` lists the new `PricingConfig` instead of
     `TemperatureSourceConfig` and `PriceService`.
   - **New tests:** `OuFitWindowTest`, `LookAheadGuardTest`, `ParquetTemperatureSourceTest`, the
     ArchitectureTest additions, and a use-case-level test per check in the "order of checks"
     criterion.
   - Recommended: approving this spec approves exactly these test changes. Anything else goes back
     to the owner.
2. **Names.** ADR 0006's table used `LoadTemperaturesPort` and a new invalid-input exception name.
   Recommended: keep `TemperatureSource`, `CityNotFoundException` and `InvalidRequestException`
   (moved, not renamed). It is fewer test edits, and the names already read as business terms.
   Amend the ADR table. The alternative is to rename as the ADR said, which changes about 15 test
   files' imports and fakes.
3. **`@Service` or `@Bean`.** Recommended: `@Bean` in `config`, so the application layer has no
   Spring at all, and A6 needs no exception. The alternative is `@Service` on
   `PriceContractService`, which the doc's Allowed exceptions permit; A6 would then allow
   `org.springframework.stereotype..`.
