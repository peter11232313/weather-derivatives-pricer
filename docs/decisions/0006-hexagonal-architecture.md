# 0006 — Hexagonal architecture for the pricer

- Status: accepted
- Date: 2026-12-02
- Rules: [docs/architecture.md](../architecture.md)
- Migration: [spec 009a](../specs/009a-hexagonal-package-moves.md) and
  [spec 009b](../specs/009b-hexagonal-ports-and-use-case.md), both done

## Context
The owner wants every future change to the Spring Boot app (`pricer/`) to follow one written
architecture: hexagonal (ports and adapters), as set out in `docs/architecture.md`. That document
is written for a typical database-backed service. This one is a read-only pricing service: it reads
Parquet files and computes prices, with no database, writes, transactions or messaging.

A study of `main` at `0161268` found:
- **The core is already clean.** `index`, `contract`, `model` and `backtest` import nothing from
  Spring, `api` or `data`. They do not read the system clock, and the only randomness is OU's
  generator built from the caller's seed. Their tests run without Spring.
- **12 breaches**, all in `api` and `data`:
  1. `PriceService` catches `data.CityFileNotFoundException`, an adapter class (D1, OUT6).
  2. `PriceService` takes `PriceRequest` and returns `PriceResponse`, and maps the DTOs itself
     (AP2, AP3, AP4, MAP1).
  3. `PriceController` calls the concrete `PriceService`, not an inbound port (D4, AP1).
  4. The outbound port `TemperatureSource` is in `api` (D3).
  5. Business rules sit in `PriceService`: the look-ahead guard, the OU fit window and its hindcast
     trim, and the 100-year fit limit (DM2, AP5). The fit window is also copied into `backtest`
     (DEVELOPMENT-LOG 5o.3).
  6. `OuVarianceRatio`, a domain calculation, sits in `api` (DM2).
  7. `PriceService` takes `PricerProperties`, a Spring configuration record (C2).
  8. There is no dedicated adapter class: `ParquetTemperatureLoader` does not implement the port,
     and a lambda in `TemperatureSourceConfig` wraps it (C1, D6).
  9. `CityNotFoundException` and `InvalidRequestException` are thrown by `PriceService` (the future
     application service) but live in `api`.
     There is no common exception base (E1, DM7).
  10. No Bean Validation (IN3).
  11. Error bodies are `{error, message}`, not `ProblemDetail` (E3).
  12. No ArchUnit test (EN1).

Status after the migration: breaches 1–9 and 12 are fixed (specs 009a, 009b); 10 and 11 remain
as deviations 5 and 6.

## Decision
Adopt `docs/architecture.md` for all Java code in `pricer/`, with the deviations below.

**Target packages** (under `com.weatherderivatives.pricer`):

| Package | Holds (from today's code) |
| --- | --- |
| root | `PricerApplication` only; component scan must cover every package |
| `domain.index` | `DailyTemp`, `DailyTemps`, `HddIndex` |
| `domain.contract` | `ContractType`, `HddContract`, `HddPayoff`, `SettlementIndex` |
| `domain.pricing` | today's `model`, plus `OuVarianceRatio` and the new `OuFitWindow` and `LookAheadGuard` |
| `domain.backtest` | today's `backtest` |
| `domain.exception` | the abstract `PricerException` base; `TemperatureDataException`, `CityNotFoundException`, `InvalidRequestException` (names kept, spec 009b) |
| `application.port.in` | `PriceContractUseCase` (also holds the OU API limits, so the web adapter can read them under D4), `PriceContractCommand`, `PriceContractResult` |
| `application.port.out` | `TemperatureSource` (name kept, spec 009b). The settlement currencies reach the service as a plain map from `config` (C2), not through a port |
| `application.service` | `PriceContractService`, plain Java, declared as a `@Bean` in `config` |
| `adapter.in.web` | controller, request/response records, `ApiError`, `ApiExceptionHandler`, web mapper, `StrictJsonConfig` |
| `adapter.out.file` | `ParquetTemperatureSource` implementing `TemperatureSource`; `ParquetTemperatureLoader`; `CityFileNotFoundException`, which stays inside the adapter (translated to the domain `CityNotFoundException`) |
| `config` | `PricerProperties`, `PricingConfig` (bean wiring) |

**Deviations from `docs/architecture.md`:**

| # | Rule | Decision | Why |
| --- | --- | --- | --- |
| 1 | Package structure (`domain/model, service, event, exception`) | Feature sub-packages: `domain.index`, `domain.contract`, `domain.pricing`, `domain.backtest`, `domain.exception`. The ArchUnit rules target `..domain..`. | The doc allows packaging by feature once a service has more than one area. These four are separate areas with their own specs. |
| 2 | DM5, DM6 (value objects for units, typed IDs) | **Permanent:** not adopted. Units stay in names (`hddDegC`, `tickGbpPerDegC`), as AGENTS.md says. | Wrapping every `double` would touch every pricing class and test, slow the Monte Carlo inner loop, and add no check that the naming rule and the known-answer tests do not already give. There are no aggregate IDs. |
| 3 | DM4 (rich models) | **Permanent:** the static analysis classes (`BurnAnalysis.run`, `OuSimulation.simulate`) are domain services. | Pricing is functions of data, not state changes on entities. DM4 is a SHOULD. |
| 4 | E1 (only domain exceptions) | **Permanent:** the JDK's `IllegalArgumentException` and `NullPointerException` stay for bad arguments, as `docs/java-style.md` requires. Our own exceptions get a `PricerException` base (spec 009b). | The standard Java contract; the doc now states this as an allowed exception. |
| 5 | IN3 (Bean Validation) | **Deferred** to a later API-change spec. Until then, required fields are checked by hand, in the order spec 006 fixes. | Needs a new dependency (`spring-boot-starter-validation`). It would also report all missing fields before the look-ahead guard and change the error messages, which is a change to the public API. |
| 6 | E3 (`ProblemDetail`) | **Deferred** to the same API-change spec. The `{error, message}` body stays. | It changes the body clients see. |
| 7 | EN2 (separate build modules) | **Permanent:** one Gradle module plus ArchUnit. | A small service; ArchUnit gives the same protection without the build split. |
| 8 | Testing table (Mockito, `@WebMvcTest`) | **Permanent:** hand-written fakes and `@SpringBootTest` + MockMvc endpoint tests stay, as `docs/java-style.md` says. ArchUnit (the core library `com.tngtech.archunit:archunit`, test scope, run from plain JUnit tests so no second test engine has to match JUnit 6) is the one new dependency, added in spec 009a with its reason in the PR. | No mocking library has been needed so far. End-to-end endpoint tests pin the JSON field set. |

The read-only service row in the doc's Allowed exceptions also applies. DM9, T1–T4, OUT3, OUT4,
IN6, E4 and TS3 have nothing to apply to here.

## Migration
- **Spec 009a: package moves and ArchUnit (done).** Classes and tests moved to `domain.*`,
  `adapter.out.file` and `adapter.in.web`; only `package` and `import` lines changed.
  `PricerApplication` moved to the root package. `ArchitectureTest` checks a framework-free domain,
  D1 for the domain, no hidden clock or randomness, no cycles (D7) and `adapter.out` not
  depending on `adapter.in` (half of D5).
  - **Amended (owner, spec 009a):** the rest of `api`, including `PriceService`, `TemperatureSource`
    and the configuration classes, sits in `adapter.in.web` for now. Splitting them into
    `application` and `config` needs the logic changes of 009b; done earlier, it would add
    breaches and a web↔config cycle. So the other half of D5 (`adapter.in` → `adapter.out`,
    today breaches 1 and 8) and the `config` package also come in 009b.
- **Spec 009b: ports and use case (done).**
  - Add `PriceContractUseCase`, its command and result, and a web mapper. Move the port into the
    core. The Parquet adapter implements it and translates the missing-file error (breaches 1–4,
    7, 8).
  - Move `OuFitWindow` and `OuVarianceRatio` into the domain, so `PriceService` and `backtest`
    share one fit window (breaches 5, 6).
  - Add the `PricerException` base (breach 9).
  - Move `PriceService` to `application.service` and the configuration classes to `config`.
  - Extend ArchUnit with D4, the other half of D5 and a framework-free application layer.
  - **As built (owner, spec 009b):** `PriceService` was split rather than moved: request checks
    and DTO building went to `PriceWebMapper`, the rules to `PriceContractService`, look-ahead
    and the fit window to the domain. The names `TemperatureSource`, `CityNotFoundException` and
    `InvalidRequestException` were kept. The service is a `@Bean`, so the application layer has
    no Spring at all. `ArchitectureTest` A6–A10 check the application layer and the adapters.
- **After the migration** every MUST rule holds apart from the deviations above. New code
  follows `docs/architecture.md`; a reviewer blocks a new breach.

## Consequences
- Each future feature has a fixed place:
  - a new pricing method goes in `domain.pricing`;
  - a new endpoint gets an inbound port and a web adapter;
  - a new data source is an outbound adapter.
- The OU fit window gets one home, removing the copy between the API and the backtest and the parity
  test that only guards it.
- Specs 009a and 009b touch most files and test files, by moving them. Test moves change only
  `package` and `import` lines; any test whose calls change (for example, `PriceServiceTest` once
  the service takes a command) needs the owner's OK, per AGENTS.md.
- `docs/java-style.md`, AGENTS.md and the `code-reviewer` agent point here, so humans and agents get
  one rule set.
