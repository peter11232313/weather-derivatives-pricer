# AGENTS.md — weather-derivatives-pricer

Prices HDD/CDD weather derivatives on European cities using ERA5 temperatures.
Portfolio project: code quality and correctness matter more than features.

## Commands
- Java build + tests: `cd pricer && ./gradlew test` (Git Bash; PowerShell: `.\gradlew.bat test`)
- Single test: `./gradlew test --tests "*HddIndexTest"`
- Format/lint: `./gradlew spotlessApply` · Python: `ruff check --fix && ruff format`
- Python tests: `cd data-prep && pytest -q`
- Run API: `./gradlew bootRun` → POST http://localhost:8080/price

## Structure
- `data-prep/` Python: ERA5 → daily Tmax/Tmin per settlement station → `data/processed/` → (publish) → `data/pricer/<city>.parquet`
- `pricer/.../domain` (no Spring): `index` degree-day indices · `contract` payoffs (call/put/swap/collar, tick, cap) · `pricing` burn, index-distribution, daily OU sim · `backtest` walk-forward · `exception`
- `pricer/.../application` `port/in` use case (`PriceContractUseCase`, command, result) · `port/out` `TemperatureSource` · `service` `PriceContractService` (no Spring)
- `pricer/.../adapter/in/web` REST layer (controller, DTOs, `PriceWebMapper`) · `.../adapter/out/file` Parquet source · `.../config` properties and bean wiring · `PricerApplication` in the root package
- Specs: `docs/specs/NNN-*.md` · Decisions: `docs/decisions/`
- Java layout and rules (hexagonal): `docs/architecture.md` + ADR 0006; `ArchitectureTest` enforces them

## Rules
- Read the relevant spec before coding; if none exists, stop and ask for one.
- Java code follows `docs/java-style.md` (types, errors, tests, Spring Boot in adapters and `config` only).
- Java code follows `docs/architecture.md` (hexagonal: dependencies point inward, the core talks to the outside only through ports) with the deviations in ADR 0006.
- Python code follows `docs/python-style.md` (structure, errors, atomic writes, pytest).
- Write or update tests first; never weaken or delete a failing test to make it pass.
- Units in names: `tempC`, `hddDegC`, `notionalGbp`. Dates are `LocalDate` in UTC.
- Daily mean T = (Tmax + Tmin) / 2 unless the spec says otherwise; HDD = max(0, base − T).
- Monte Carlo takes an explicit seed; results must be reproducible.
- No new dependencies without saying why in the PR description.
- Never commit data files, API keys or `~/.cdsapirc`.

## Definition of done
- All tests green, lint clean, new public methods have Javadoc.
- Known-answer test added for any new pricing formula.
- Spec's acceptance criteria ticked; README updated if behaviour changed.
