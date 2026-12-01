# 009a — Hexagonal package layout and architecture test

## Why
ADR 0006 adopts `docs/architecture.md` (hexagonal) for `pricer/`. Rules that the build does not
check erode (EN1). This spec moves the existing classes into the target packages without changing
any behaviour, and adds an ArchUnit test, so `./gradlew test` fails when new code breaks the rules
that already hold. Spec 009b then adds the ports and use case and fixes the remaining breaches.

## Scope
In:
- **Moves only.** Each class keeps its name, body and visibility. Only the `package` line, the
  `import` lines and Javadoc `{@link}` references to moved types change. Use `git mv`, so history
  follows the file.

| From | To |
| --- | --- |
| `index` (`DailyTemp`, `DailyTemps`, `HddIndex`) | `domain.index` |
| `index.TemperatureDataException` | `domain.exception` |
| `contract` | `domain.contract` |
| `model` | `domain.pricing` |
| `backtest` (incl. `package-info`) | `domain.backtest` |
| `data` (`ParquetTemperatureLoader`, `CityFileNotFoundException`) | `adapter.out.file` |
| `api.PricerApplication` | root package `com.weatherderivatives.pricer` |
| the other 21 `api` classes | `adapter.in.web` (interim; see below) |

  - Tests move with their classes, to the same package, because many use package-private members.
    Only `package` and `import` lines change.
  - The `runLondonBacktest` task's `mainClass` follows the runner to `domain.backtest`.
- **Interim placement of the `api` classes.** `PriceService`, `TemperatureSource`,
  `TemperatureSourceConfig`, `PricerProperties` and `StrictJsonConfig` all go to `adapter.in.web`
  for now. 009b splits them into `application` and `config`.
  - They cannot be split now without logic changes. `PriceService` takes and returns web DTOs, and
    reads `PricerProperties`. Moving it to `application`, or the configuration classes to
    `config`, would add new breaches (D1, and the adapter-to-config rule) and a web↔config cycle.
  - Keeping them together leaves one known cross-adapter dependency, web → file
    (`CityFileNotFoundException` and the Parquet loader). That is ADR 0006 breaches 1 and 8,
    fixed in 009b.
- **Architecture test** `ArchitectureTest` in the root test package. It imports the production
  classes of `com.weatherderivatives.pricer`, excluding tests, with ArchUnit's
  `ClassFileImporter`, and checks 5 rules:
  - **A1, domain framework-free (DM1):** classes in `..domain..` do not depend on
    `org.springframework..`, `jakarta..`, `com.fasterxml.jackson..` or `tools.jackson..`.
  - **A2, domain depends only inward (D1):** classes in `..domain..` do not depend on
    `..adapter..`, `..application..`, `..config..`, or the root-package `PricerApplication`.
  - **A3, no hidden clock or randomness in the domain (DM8, D2):** the rule from
    `docs/architecture.md`. No-argument `now()` on `LocalDate`, `LocalDateTime`, `Instant`,
    `ZonedDateTime` and `OffsetDateTime`; `Clock.systemUTC()`, `Clock.systemDefaultZone()`,
    `System.currentTimeMillis()`, `UUID.randomUUID()`, `Math.random()` and `new Random()`.
  - **A4, no cycles (D7):** the slices `com.weatherderivatives.pricer.(*).(*)..`, i.e. each
    `domain.*` and `adapter.*` package, are free of cycles.
  - **A5, outbound adapters do not call inbound ones (D5, half):** `..adapter.out..` does not
    depend on `..adapter.in..`. The other half, `adapter.in` → `adapter.out`, is added in 009b,
    together with D4 and the framework-free application layer.
- **The rules are not vacuous.** For each rule, a test imports a small set of deliberately
  breaking fixture classes and asserts that the rule fails, naming the fixture class. The fixtures
  live in a test-only package that the production import never sees (for example
  `archfixture.domain..`).
- **Docs:**
  - AGENTS.md Structure;
  - `docs/java-style.md` (the "until spec 009a" notes become the new package names);
  - README, wherever it names a package;
  - ADR 0006 Migration: record the interim placement and that D5 completes in 009b;
  - CHANGELOG, PROGRESS, DEVELOPMENT-LOG.

Out:
- Any logic, signature, visibility or message change. Ports, the use case, the command, the web
  mapper, `OuFitWindow`, the `PricerException` base (all 009b).
- Bean Validation, `ProblemDetail` (ADR 0006 deviations 5–6).
- Older specs keep their old package names: they record what was true when they were written.

## Inputs & outputs
- **New test dependency:** `com.tngtech.archunit:archunit`, the core library, test scope only,
  pinned in `gradle/libs.versions.toml` at the latest 1.x release at implementation time.
  - Why the core library and not `archunit-junit5`: the rules run from plain JUnit `@Test` methods
    (`rule.check(classes)`), so no second JUnit Platform test engine has to match JUnit 6.1.
  - The PR states the reason, per AGENTS.md.
- No change to the REST contract, the library API (apart from package names), or any output.
  - Example: `POST /price` for London, Jan call K 400, 1991–2023, target 2024, with `ou` seed 42,
    returns the same JSON byte for byte.
  - `runLondonBacktest` prints the same tables as recorded in PROGRESS: Jan OU mean CRPS 23.18,
    paired −2.35 ± 1.41.

## Acceptance criteria
- [x] **Same tests, same results.** The set of test method names (class simple name + method +
  parameter display name) before and after is identical: 706 tests, all green. Only the package
  part of each test's id changes.
- [x] **Moves only.** `git diff -M main` shows every moved file as a rename. Each changed line is
  a `package`, `import` or Javadoc `{@link}`/`{@code}`/`@throws` package reference (and its
  re-wrap by google-java-format), or one of these:
  - the `runLondonBacktest` `mainClass`;
  - the new `ArchitectureTest`, its fixtures, and the ArchUnit catalog and build lines;
  - docs;
  - `.gitignore`: the bare `out/` rule is anchored to `/out/` and `/pricer/out/`, because it
    hid every folder named `out`, including `adapter/out/` (found during implementation).
- [x] **Target layout.** No class remains in `api`, `data`, `index`, `contract`, `model` or
  `backtest`. `PricerApplication` is the only class in the root package.
  `./gradlew bootRun` starts, and `GET /health` returns `{"status":"ok"}`, which shows that the
  component scan finds the web adapter from the root package.
- [x] **A1–A5 pass** on the production classes.
- [x] **Each rule fails on its fixture.** Given a fixture class that breaks A1 (imports
  `org.springframework.stereotype.Component` in a `domain` package), then A1 fails and the
  message names the fixture class. Likewise for:
  - A2: a domain class referencing an `adapter` class;
  - A3: a domain class calling `LocalDate.now()`. A domain class calling
    `LocalDate.now(Clock)` passes A3;
  - A4: two packages referencing each other;
  - A5: an `adapter.out` class referencing an `adapter.in` class.
- [x] **A3 allows the seeded OU generator.** `OuSimulation`, which builds its generator from the
  caller's seed with `RandomGeneratorFactory`, passes A3 (covered by A3 passing on production).
- [x] **Output unchanged.**
  - The endpoint tests (`PriceEndpoint*Test`, field set and values) pass unchanged apart from
    their package lines.
  - `runLondonBacktest` still prints the PROGRESS tables (manual check, recorded in the PR).
- [x] All tests green, spotless and javadoc clean. CHANGELOG updated. README, AGENTS.md,
  `java-style.md` and ADR 0006 name the new packages.

## Open questions
1. **Approving this spec also approves the test moves.** The 39 test files change only their
   `package` and `import` lines; no assertion, name or input changes. AGENTS.md needs the owner's
   OK for test edits, so the recommendation is that approving the spec counts as that OK. Any
   other test change still goes to the owner.
2. **The interim placement differs from ADR 0006's Migration paragraph.** The ADR planned D5 in
   009a, and configuration classes in `config`. Recommended: do it as above, and amend the ADR in
   this PR. The alternative is to do 009a and 009b in one change, which is larger and mixes
   moves with logic.
3. **ArchUnit core vs `archunit-junit5`.** Recommended: the core library (see Inputs & outputs).
   With `archunit-junit5` the rules could be `@ArchTest` fields, as in `docs/architecture.md`, but
   it adds a test engine whose JUnit Platform version must match 6.1.
