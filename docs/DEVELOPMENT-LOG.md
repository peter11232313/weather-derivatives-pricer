# Development log — difficulties, confusions, resolutions and decisions

_Covers 2026-11-16 .. 2026-11-17: specs 001–003, the first real ERA5 runs and the tooling
around them._ Formal decisions live in [`docs/decisions/`](decisions/) (ADRs) and the
specs; this log records **how we got there**: what went wrong, what was unclear, and
what we chose. Each entry: **Problem → Resolution**, with a pointer where one exists.

**Keeping it current** (CLAUDE.md rule): every new difficulty, confusion, open question or
final decision is added here with its resolution and rationale, in the section it belongs
to (numbered on), and moved out of "Still open" once resolved.

Contents
1. [Tooling and environment](#1-tooling-and-environment)
2. [Spec 001 — HDD index engine](#2-spec-001--hdd-index-engine)
3. [Spec 002 — ERA5 → daily station temperatures](#3-spec-002--era5--daily-station-temperatures)
4. [Real data runs and Copernicus downloads](#4-real-data-runs-and-copernicus-downloads)
5. [Spec 003 — contract payoffs and burn analysis](#5-spec-003--contract-payoffs-and-burn-analysis)
6. [Workflow lessons](#6-workflow-lessons)
7. [Decision index](#7-decision-index)
8. [Still open](#8-still-open)

---

## 1. Tooling and environment

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 1.1 | A test request to create `data/raw/test.txt` was blocked by the project hook. | Working as designed: the hook protects raw ERA5 downloads from agent edits. Not bypassed. |
| 1.2 | `.gitignore` entry `data/` would also have ignored the Java package `com/weatherderivatives/pricer/data/`. | Anchored to the repo root: `/data/`. |
| 1.3 | Pinning the Gradle wrapper checksum: forcing a re-download needed `rm -rf`, which settings deny. | Took the SHA-256 from Gradle's published `.sha256` file instead; wrapper is sha256-pinned (Gradle 9.9.1). |
| 1.4 | JDK 21 was installed after the Claude Code session started, so `java`/`javac` are not on the tool shell's PATH. | Commands set `JAVA_HOME="/c/Program Files/Java/jdk-21.0.12.1"` explicitly; restarting Claude Code fixes it permanently. |
| 1.5 | The `test-writer` subagent may only write test files, so it could neither add the DuckDB test dependency (spec 001) nor create main-code stubs (spec 003). | The main session added DuckDB (user-approved) and wrote the stubs, so the Java tests compile and fail for the right reason. |
| 1.6 | `pip install -e` produced `dataprep.egg-info/`. | Added `*.egg-info/` to `.gitignore`. |
| 1.7 | `/tmp` paths from Git Bash did not resolve for Windows Python. | Temporary scripts and logs go in the session scratchpad. |
| 1.8 | numpy deprecation warning for a generic `timedelta64`. | Use `np.timedelta64(1, "D")`. |
| 1.9 | Shell heredocs containing quotes failed to parse in the Git Bash tool ("unexpected EOF"). | Write edit scripts to a file and run them; or use the file tools. |
| 1.10 | A long real download run in the background was killed by Claude Code under memory pressure. | Long downloads run in the user's own terminal; the command is restartable and skips finished years. |
| 1.11 | Repo setup: default branch and visibility. | Renamed `master` → `main`; private GitHub repo; CI (`.github/workflows/ci.yml`) runs Java (spotless + tests) and Python (ruff + pytest). |
| 1.12 | JDK compiler and Windows tool messages (`javac`, `tasklist`) print in the machine's Chinese locale. | Cosmetic only; tests match our own message text, not JDK wording. |

## 2. Spec 001 — HDD index engine

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 2.1 | Which Java Parquet reader? parquet-java needs Hadoop (and `winutils.exe` on Windows); DuckDB is ~77 MB. | **Hardwood 1.0.1.Final** at runtime, snappy-java runtime-only, DuckDB JDBC for test fixtures only — [ADR 0001](decisions/0001-parquet-reader.md). |
| 2.2 | Hardwood cannot read zstd (polars' default), LZ4 or Brotli. | Spec 001 lists supported codecs; data-prep must write **Snappy** explicitly. |
| 2.3 | User question: can float32 temperature columns be accepted? | Yes — float32 is accepted and **widened exactly** (`0.1f` → `0.10000000149011612`); integer/decimal types rejected naming the column. |
| 2.4 | Review: ±Infinity passed validation and produced NaN/Infinity HDD silently. | `DailyTemp` and `dailyHddDegC` reject non-finite values; a non-finite base is rejected. |
| 2.5 | Review: Hardwood throws unchecked exceptions for bad codecs/corrupt pages, escaping the documented contract. | Loader wraps `IOException` and `RuntimeException` as `TemperatureDataException` naming the path. |
| 2.6 | Review: `(tmax + tmin) / 2` overflows near `Double.MAX_VALUE`. | `meanTempC = tmax/2 + tmin/2` in one shared helper; bit-identical for physical values. |
| 2.7 | Open question: round the index to settlement precision? | Index engine stays at **full precision**; rounding is a per-contract term (became spec 003 / ADR 0004). |
| 2.8 | Open question: daily Tmax/Tmin from hourly `t2m` or from `mx2t`/`mn2t`? | **`mx2t`/`mn2t`**; day D = values stamped D 01:00..D+1 00:00 — [ADR 0002](decisions/0002-daily-tmax-tmin-source.md). |
| 2.9 | Open question: city value = nearest grid cell, 3×3 mean, or something else? | **Bilinear interpolation to the settlement station**, nearest land cell for coastal stations; nearest/3×3 kept as diagnostics — [ADR 0003](decisions/0003-city-value-at-settlement-station.md). The `era5-data` skill was updated to match. |
| 2.10 | Physical range check (−90..60 °C): Python, Java or both? | **Java loader only**, as spec 001 amendment A (done 2026-11-20, see 2.11–2.14). |
| 2.11 | Planner: `v < MIN \|\| v > MAX` is true for ±∞, so infinities would get the range error instead of `DailyTemp`'s "non-finite" one. | Range-check only when both values are finite; a row with one non-finite and one out-of-range value gets the non-finite error (new criterion, owner OK). |
| 2.12 | Planner: the criterion "range before `tmin > tmax`" used a kelvin Tmax with a normal Tmin, which never trips `tmin > tmax`, so it could not detect the order. | Criterion reworded to use a kelvin Tmin (10.0 / 275.15); the kelvin-Tmax case is kept (owner OK). |
| 2.13 | Reviews (code, quant): no blockers. Some assertions were loose (kelvin test did not pin the column/row; "no `tmin_c` anywhere" could match the temp path). | Assertions added/tightened, limits also tested in the other column, float32 rounding of 60.000001 noted (owner OK). Javadoc states the check order. |
| 2.14 | Quant: a winter-only °F file (London Nov–Mar mostly < 60 °F) or tenths of °C on cold days passes the range check and gives near-zero HDD. | Out of scope; recorded as an open question (whole-file plausibility or a units field in metadata). Our own pipeline always writes °C. |

## 3. Spec 002 — ERA5 → daily station temperatures

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 3.1 | User requirement: downloaded, processed and pricer-read files must be separate. | Three folders: `data/raw` → `data/processed` (staging) → `data/pricer`, written only by a validating `publish` step. |
| 3.2 | Day D needs D+1 00:00, so the last day of a year needs the next year's first hour. | Year file Y covers `[Y-01-01 00:00, Y+1-01-01 00:00)`; the final 00:00 comes from the next year's file, else a one-step file `era5_<city>_<Y+1>0101T00.nc`. |
| 3.3 | Contract check between Python output and the Java loader: automated or manual? | User chose a **documented manual check** (README); done on the first real run. |
| 3.4 | The new CDS splits `mx2t`/`mn2t` into separate netCDF files by GRIB step type and returns a zip. | **Option A (user-approved):** request `download_format: zip`, merge parts with `xr.merge(compat="no_conflicts", join="exact")`, validate as netCDF with the needed variables **before** rename. Spec 002 amended. |
| 3.5 | Review: a station exactly on a grid line flipped to nearest-land through rounding, because zero-weight cells counted in the land check. | Land check uses only cells with weight > 1e-9 (ADR 0003 note); interpolation no longer depends on xarray dimension order. |
| 3.6 | Review: damaged zips, garbage downloads, misaligned parts, raw files on another grid, missing variables, stations near a pole or ±180°, start after end, missing registry or `~/.cdsapirc`, locked files on Windows all surfaced as tracebacks or silent NaN padding. | Each became a clear `DataPrepError` subclass; zip detection by magic bytes; `join="exact"` rejects mismatched time axes. Covered by `test_review_fixes.py` and fake-CDS modes (`zip_corrupt`, `zip_misaligned`, …). |
| 3.7 | pandas imported directly but not declared. | Declared in `pyproject.toml`. |
| 3.8 | CLI run outside a checkout, and city names duplicated in error messages. | `repo_root()` fails clearly (exit 1); the city is prefixed only if not already named. |
| 3.9 | AGENTS.md described the old single-folder flow. | Line updated (user-approved) to `data/processed` → (publish) → `data/pricer`. |

## 4. Real data runs and Copernicus downloads

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 4.1 | First real run (London, Dec 2024): would real Copernicus files match the synthetic tests? | Zips arrived and the option-A merge worked. 31 rows, bilinear, December HDD(18) 333.8. Java read `data/pricer/london.parquet` **bit-identically** (HDD 333.8037287138665). |
| 4.2 | How much disk does 1991–2024 need? | Measured, not guessed: ~1.7 MB per raw year → **~60 MB** total, against 11 GB free. Raw files can be deleted after publishing. |
| 4.3 | One year took 3–6 hours. Is the code slow? | File timestamps showed **~3 h in the Copernicus queue** per request and ~1 minute to process/download. Server-side load (ECMWF forum reports the same in 2026); request size barely matters. |
| 4.4 | 1992 was ready on the server at 14:10 but saved locally at 17:13. | Lost on the client side (PC asleep or the command stopped). Keep the PC awake during downloads. |
| 4.5 | User downloaded a zip manually from the CDS website into `data/raw`. | Inspected without extracting: it was 1992 again, **value-identical** to `era5_london_1992.nc`. The pipeline ignores non-matching file names; safe to delete. |
| 4.6 | Running 4 downloads in parallel → "exceeding the max allowed requests". | Copernicus caps queued requests per user (limits are dynamic and undisclosed). **Run one download at a time.** Rejected requests left no partial files. |
| 4.7 | How to cut total wait instead? | Options recorded: several years per request (~3 years fits the published ~60,000-item cap; needs a spec 002 amendment and a test request); ECMWF ARCO/Google ERA5 mirrors (no queue, new dependencies, ADR change). The CDS "ERA5 time series" dataset was ruled out: nearest grid point only (conflicts with ADR 0003) and `mx2t`/`mn2t` unconfirmed. |
| 4.8 | A range ending 31 December triggers an extra next-year 00:00 request (another queue wait). | For partial work, end ranges on **12-30**. |
| 4.9 | Use the two downloaded years while waiting? | Processed **1991-01-01..1992-12-30** (730 rows, no gaps; winter 1991/92 HDD 1898.45); published; Java = Python bit for bit. Publishing replaced the Dec 2024 test file. |
| 4.10 | ERA5 at Heathrow looks ~1 °C cooler than station records, with lower summer peaks. | Expected for gridded reanalysis vs an airport station; not a bug. Flagged for later bias analysis before real pricing. |

## 5. Spec 003 — contract payoffs and burn analysis

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 5.1 | Which next step while downloads run? | Burn analysis first (user choice): it can be built and tested on synthetic data. |
| 5.2 | Round the daily **HDD** or the daily **mean temperature**? | User chose **half-up rounding of each day's HDD**, opt-in per contract. |
| 5.3 | How to label a Nov–Mar season? | By the year of its first accrual day (1991 = winter 1991/92). |
| 5.4 | Detrend the 1991–2024 burn? | Not in spec 003; the warming bias is accepted and documented. Detrending is the next model spec. |
| 5.5 | Planner questions: a record can't default `baseC`; null terms; meaning of the contract's year; error type for missing days. | `HddContract.of(...)` uses 18 °C; nulls → `NullPointerException` naming the field; the year is a template shifted by `forSeason`; reuse `TemperatureDataException` with the season prefixed and the cause kept. |
| 5.6 | Java tests cannot fail "for the right reason" until the API exists. | Commit tests **with** stubs that throw `UnsupportedOperationException`; confirmed all 81 new cases failed only on that. |
| 5.7 | **Quant blocker:** rounding the binary double sent exact ties down, e.g. 18 − (6.9 + 1.8)/2 = 13.649999999999999 → 13.6 instead of 13.7. 9.6% of 0.1 °C ties were wrong, always downward (a settlement bias). | Daily HDD is computed in **exact decimal** (`BigDecimal.valueOf` of Tmax/Tmin/base) before half-up rounding. Re-review enumerated 630,900 cases: 0 wrong. Spec amended, **user-approved**; [ADR 0004](decisions/0004-settlement-rounding-daily-hdd.md). |
| 5.8 | Review NITs: negative index accepted; `-0.0` strike broke record equality; locals without units; missing null/rounded-path tests. | Fixed test-first: negative index rejected, strike normalised, unit-suffixed names, new tests. |
| 5.9 | Market-convention points a desk would raise. | Added `burnPriceStdErrorGbp()`; documented the leap-day mix (151/152-day seasons), no detrending, and the caller's look-ahead responsibility. Leap-day policy and a daily-mean rounding option deferred. |
| 5.10 | A hand-computed expected value in a new test was wrong (11,893.15). | Recomputed before running: **11,893.04**. Known answers are now computed independently, not by eye. |
| 5.11 | Does it work on real data? | January call, K=400, tick £20, seasons 1991–1992: burn **£764.05** (full precision) / **£762.00** (1 dp), matching an independent Python calculation. |
| 5.12 | Shipping. | Merged via PR #5 (`0e6f861`), CI green; 158 Java tests. |

## 5b. Spec 004 — detrended burn

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 5b.1 | Detrend daily temperatures or the seasonal HDD index? | **Daily temperatures** (shift Tmax and Tmin). HDD is `max(0, base − T)`: a linear trend on the index can extrapolate below zero, whereas shifted temperatures above the base correctly give 0. |
| 5b.2 | Fit the trend to each season's accrual-period mean or to the calendar-year mean? | **Accrual-period mean**: captures warming in the contract's own months (e.g. winter), at the cost of noisier points. |
| 5b.3 | Minimum seasons for a trend? | **10** (owner's choice) to avoid fitting noise; the draft's 3-season examples were redone over 2001–2010 with target 2011, including a noise pattern built to leave the slope at exactly 0.2 °C/yr. |
| 5b.4 | Target season fixed (`last + 1`) or explicit? | **Explicit `targetSeasonYear`**. |
| 5b.5 | Planner: add the trend shift in binary double or in exact decimal? After a shift, a 0.1 °C rounding tie could go either way. | **Double** (owner OK'd the plan): the shift is a statistical estimate far noisier than 1 ulp, so decimal would be false precision. Noted in ADR 0004. |
| 5b.6 | Planner: expose the trend intercept or R²? Wire into `/price`? | **No** for now: not in the spec; there is no REST layer yet. |
| 5b.7 | A flat history must give exactly the raw burn, but a naive OLS (`m − mean(m)`) can leave a 1-ulp slope. | Slope numerator summed as `x·(m_high − m_low)` over symmetric year pairs, so equal season means give a slope of exactly +0.0. |
| 5b.8 | The spec's rounding example (means 10.04 + 0.1k) could not tell "round after shift" from "round raw HDD, then shift". | Test-writer added a 0.13 °C/yr case: correct 207.7 vs wrong-order 205.53. |
| 5b.9 | Plan had two implementation commits (trend fit, then shifted burn). | One commit: the code was small; noted rather than split artificially. |
| 5b.10 | Quant review: at 10 seasons the slope's standard error (~0.17 °C/yr for σ≈1.5 °C) is several times the real warming signal, and it was not reported. | Added `slopeStdErrDegCPerYear()` (known answer 0.110 for the noise example); Javadoc says the burn std dev excludes trend uncertainty and uses n − 1. |
| 5b.11 | Look-ahead is worse than in spec 003: the priced season would feed both the trend and the burn. | Javadoc and README: end the window before the target; normally target = last + 1. |
| 5b.12 | Code review: a huge season range (e.g. 0..Integer.MAX_VALUE) allocated an array up front (OOM / negative size) before reading data. | Season means collected as they are read, so it fails on the first missing day; test added. |
| 5b.13 | Shift reported as −0.0 for a zero slope with a target before the season; overflowing shifts lost the season context; the range message said "burn analysis". | `+ 0.0` normalisation; second pass wraps errors with the season; message names "detrended burn analysis (trend fit)". The unused `firstSeasonYear` parameter of the OLS helper was kept (would mean editing tests for no behaviour change). |
| 5b.14 | Desk concerns raised, deferred: the trend is fitted on the contract months only (noisy for one-month contracts); a uniform shift moves only the mean, not the cold tail; far-future targets scale the shift linearly. | Recorded in PROGRESS.md open questions for a later spec. |
| 5b.15 | Shipping. | Merged via PR #7 (`70dcedf`), CI green; 195 Java tests. |

## 5c. Spec 002 amendment A — multi-year downloads

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 5c.1 | Real pricing is blocked on data: ~3 h queue per request, one request per year, parallel requests rejected. | Ask for up to N consecutive missing years per request and split the result back into year files; processing unchanged. |
| 5c.2 | How many years per request? The ~60,000-item cap is old and unconfirmed. | **Default 3, maximum 3** (owner OK; 3 × 17,568 items fits). A live 3-year test request was written to match the code's request exactly, so Copernicus's cache may serve it again when the feature runs. |
| 5c.3 | One year of a multi-year response is incomplete: discard the chunk or keep the complete years? | **Keep the complete years** (owner's choice); report and re-request only the incomplete year. |
| 5c.4 | Planner found a conflict: year files were never checked for completeness, so a range ending in the current, unfinished year downloaded fine; the new check would make it fail. | **Check every year** (owner OK): an unfinished year fails with a clear error naming the first missing hour. Our 1991–2024 range is unaffected. |
| 5c.5 | Incomplete year in a chunk: stop at once or continue? | **Continue** with later chunks and raise one error at the end (each stop would waste ~3 h queue slots); a failed request still stops at once. |
| 5c.6 | Year files are now rewritten by xarray instead of saved as the raw response bytes. | Accepted: tests require equal values, coordinates, attributes and stored dtype (no silent float32/int16 repacking). Chunk-size encodings are dropped on write so 3-year chunking cannot break a 1-year file. |
| 5c.7 | The scratchpad test script calls `_request(year=0)`, which the new `years=` signature breaks. | Acceptable for a one-off script; run it before the change lands, or adapt it. |
| 5c.8 | After implementing, 7 new tests still failed: (a) pandas 3 builds date ranges in microseconds while xarray decodes netCDF times in nanoseconds, and `assert_index_equal` compares the dtype; (b) the test filter `is_single_step_request` also matched the land-sea mask request (both ask for 1 Jan 00:00). | Diagnosed as test bugs, not code bugs; fixed only with the owner's OK (`.as_unit("ns")`; `not is_lsm_request`), in a separate commit. 311 Python tests green. A pandas 4 `check_freq` deprecation warning in the new tests remains (harmless). |
| 5c.9 | A scratch-copy check of the proposed test fixes used `rm -rf`, which the settings deny. | Not worked around; asked the owner instead. |
| 5c.10 | Code review: `_split_year` crashed with `IndexError` (a traceback, not a clean error) on a complete but unordered response, and called a repeated hour "missing". | Sort the year's hours first; report "first missing hour" or "first repeated hour". Tests added. |
| 5c.11 | Code review: a failed request after an incomplete year hid the incomplete-year message; a rejected 3-year request gave no hint. | The failed-request error now appends the incomplete years and, for multi-year chunks, suggests `--years-per-request 1`. |
| 5c.12 | Code review: nothing tested that packed int16 data (scale/offset/_FillValue, integer time units) survives the year-file rewrite. | Test added; it passed first time, confirming the reviewer's manual check. |
| 5c.13 | README still said ~36 requests and did not mention the option or the unfinished-year behaviour. | README, spec text, CHANGELOG (Added + Changed) updated: ~14 requests for London 1991–2024. |
| 5c.14 | Shipping. | Merged via PR #8 (`e512d11`). The full London build was restarted with multi-year requests. |

## 5d. Spec 002 amendment B — per-station observation windows

| # | Problem / confusion | Resolution |
| --- | --- | --- |
| 5d.1 | The owner asked whether the code supports each station's own Tmax/Tmin windows (London 08:50–08:50, Paris 06–06 / 18–18, Amsterdam and Essen 00–00). | No: every day is the UTC day D 01:00..D+1 00:00 for both Tmax and Tmin. Correct for Amsterdam and Essen; wrong for London and Paris. |
| 5d.2 | Why was 00–00 used for London? | Not a London decision. It came from the project-wide "dates are UTC `LocalDate`" rule and spec 001's "UTC calendar day"; ADR 0002 only chose `mx2t`/`mn2t` and aligned the hours to that day. ADR 0002 flagged that a 09–09 day "would need a separate decision", which was never made. Lesson: a default that is really a contract term must be checked per contract. |
| 5d.3 | Are the windows UTC or local time (which would shift with summer time)? | **UTC** (owner confirmed). |
| 5d.4 | ERA5 `mx2t`/`mn2t` cover whole hours; 08:50 cannot be matched. | Proposed: round to 09:00 (Met Office climatological day 09–09 UTC). |
| 5d.5 | Windows reaching into the day before `start` (London Tmin) or after `end` need hours outside the downloaded years. | Proposed: whole-day edge files replace the one-step `…0101T00` file; two extra requests for London 1991–2024. |
| 5d.6 | Order of work. | Owner: fix the windows, then reprocess London first and compare monthly HDD old vs new. The running download is unaffected (re-processing only). |
| 5d.7 | The full download runs from the main checkout and lazily imports `pipeline`/`publish` at its end; editing that tree mid-run could crash it or mix old and new code. | Work in a git worktree (`../wdp-002b`) with the same venv and `PYTHONPATH=src`, so the worktree code is imported; the manual comparison writes only to scratch folders. |
| 5d.8 | Spec decisions approved: 08:50 → 09:00; whole-day edge files replace the one-step file; window fields required (no default); Tmax(D) = window starting on D, Tmin(D) = window ending on D; London only. Planner questions: offsets keyword-only with no default; test station 0/0; `publish` also checks the windows overlap or touch. | Owner OK. Existing tests changed only as approved (fixtures gain fields/keys, one-step-file tests rewritten as edge-day tests, amendment A criterion 9 rewritten). |
| 5d.9 | Reprocessing real London data failed: `tmin_c 11.3018 > tmax_c 11.2728 on 1991-11-08`. 3 of 1,459 days (≤ 0.07 °C). Tmin came from 08–09 and Tmax from 09–10 on mornings cooling steadily through 09:00; ERA5's hourly extremes do not share the 09:00 instant. The quant reviewer raised the same as a BLOCKER; the Java `DailyTemp` also rejects tmin > tmax. | Owner chose **option 3**: with touching windows set both to the midpoint (≈ T(09:00), HDD unchanged), count in metadata `tmin_tmax_adjusted_days`; overlapping windows keep the error. Rejected: allowing tmin > tmax (Java change) and a tolerance (arbitrary). Spec decision 6, ADR 0005. |
| 5d.10 | Size of the change. | London monthly HDD (Feb 1991..Nov 1994) new − old: mean −3.94, sd 2.79, −9.21..+4.25; Nov–Mar mean −2.59, lower in 14 of 18. A systematic time-of-observation bias, not noise: a 00–24 Tmin window catches two nights. Burn and detrended burn must be rerun on the new file. |
| 5d.11 | Code review: a one-day range with offsets 23/23 returned the same edge day twice; README still described the UTC day; `publish` accepted `"09"`/`"-0"`. | Edge days de-duplicated; publish requires canonical integers; README, CHANGELOG, PROGRESS updated; tests added. |
| 5d.12 | Manual Java check on the new file. | Java loader reads it (1,459 rows); tmin == tmax on the 3 midpoint days; Jan 1994 HDD 395.197 matches Python. |
| 5d.13 | Quant re-review: the midpoint accepted any size of Tmin > Tmax, so a corrupt or swapped file would be silently flattened. | Owner OK: guard at 0.5 °C (real gaps ≤ 0.07); a larger excess is an error naming the date. Wording: HDD and CDD unchanged; republish paths named. |
| 5d.14 | Merge. | Merged via PR #9 (`4cd9fd0`); worktree and branch removed. The London build must be restarted (no download was running) to fetch 1995–2023 and the two edge days. |
| 5d.15 | Personal subagents (`code-reviewer`, `planner`, `test-writer`) lived only in `~/.claude/agents/`. | Owner: **copy, not move**, into `.claude/agents/` (identical files, no private paths). Project copies take precedence inside the repo, so future edits go there. |

## 5e. Spec 005 — index-distribution pricing

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5e.1 | Use 1995–2001 while the download runs? | Yes: `process` reads only local year files. With 09–09 windows the range is 1991-01-02..2001-12-30 (edge hours need 1990 and 2002). Published 4,016 rows; burn on 10 seasons. Detrended slopes not significant; extrapolating to 2026 multiplies noise (Jan £436 → £1,691). |
| 5e.2 | Spec decisions. | Owner OK: normal only; minimum 5 seasons for `run`, 10 for `runDetrended`; no parameter uncertainty in v1. |
| 5e.3 | Planner: the 2-season fit example contradicted the 5-season minimum. | Five seasons {360, 400, 400, 400, 440}: same μ, σ and price (owner OK). |
| 5e.4 | Normal CDF: no library in the project. Parity at 1e-9 on £10⁴ prices needs Φ(d) + Φ(−d) = 1 to ~1e-13. | In-house W. J. Cody erfc (netlib CALERF), package-private; no commons-math dependency. Coefficients checked digit for digit by the quant reviewer; max relative error 1.7e-13 over −30..10. |
| 5e.5 | Rounding can leave a capped price 1 ulp above the cap. | Capped prices clamped to [0, min(C, uncapped)] (call, put) and [−C, C] (swap); the capped formulas are pinned by the known answers. |
| 5e.6 | Identical seasons: sum / n can be 1 ulp off the common value. | When all seasons are equal, μ = that index exactly and σ = 0, so the price is the exact payoff. |
| 5e.7 | Test-writer may not write under `src/main`, so it could not add compile-only stubs. | It built them in a scratch copy; I reviewed and copied them in, then confirmed 50 of 51 new tests red. |
| 5e.8 | Quant review: a finite but huge cap made K + L overflow and the price NaN. | Treat the cap as absent when K + L is not finite (it can never bind); regression test added first. Tail known answers (Φ(−6), Φ(−20), Φ(−30)) from a 50-digit reference, because Python's `math.erfc` is off at Φ(−30) in the 13th digit. Monotonicity test moved to Cody's real breakpoint 0.46875·√2. |

## 5f. Spec 006 — REST price endpoint

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5f.1 | Next step while the download runs. | REST endpoint: the main missing piece for using the app without Java; AGENTS.md already named `bootRun` → `POST /price`. |
| 5f.2 | Spec decisions. | Owner OK: Spring Boot web starter (new dependency, justified in the PR); one call returns every method; season range always explicit. |
| 5f.3 | Planner: the loader threw the same exception for a missing file and for bad data, and an invalid name was an `IllegalArgumentException` like a bad term. | `CityFileNotFoundException extends TemperatureDataException` (missing file only) → 404; the name IAE → 404 only around the load call. Owner OK, with: `bootRun` from the repo root, detrended seasons carry mean and shift, Spring's 404/405/415 kept, 5-season minimum documented. |
| 5f.4 | Boot's BOM manages JUnit 6.0.3; the project uses 6.1.3. | Import the BOM as a Gradle platform, not `io.spring.dependency-management`, so the higher version wins (checked with `dependencyInsight`). Boot 4.1.3 chosen over the days-old 4.2.0. |
| 5f.5 | Spring Boot's default Jackson ignores unknown fields, coerces `"400"` to 400 and truncates 1.5. | `StrictJsonConfig` turns these off; tests assert the behaviour rather than trusting property names. |
| 5f.6 | `@ExceptionHandler(ErrorResponse.class)` does not compile: `ErrorResponse` is an interface. | The catch-all handler checks `instanceof ErrorResponse` and keeps Spring's status. |
| 5f.7 | Two heredoc edit scripts failed in Git Bash ("unexpected EOF while looking for matching `'`"). | Edit scripts written to scratch files and run from there. |
| 5f.8 | Code review BLOCKER: `"type": 1` was read as the enum index and priced a PUT with 200. Also `"city": true` → 404, no `Allow` header on 405, out-of-range numbers not naming the field, IAE → 400 everywhere. | Red tests first (owner OK), then `FAIL_ON_NUMBERS_FOR_ENUMS` and enum/text coercion off, headers copied, field named, library argument errors wrapped as 400 only around the contract and analysis calls; 406 `not_acceptable`; Boot `/error` never includes internals. |
| 5f.9 | Quant review: no blockers. The detrended burn is computed twice (once inside `runDetrended`). | Kept: both runs are deterministic and identical; README explains that prices are undiscounted, which uncertainties are excluded, and how to avoid look-ahead. |
| 5f.10 | The test HTML report crashed on a stale `pricer/build` folder in the working tree. | `./gradlew clean`; a clean build passes. |
| 5f.11 | Re-review after the reviewers were upgraded (2026-11-24): spec 006 was already merged, so `main...HEAD` was empty. | Reviewers given the spec path and the range `b66bd3c^1..b66bd3c^2` explicitly. code, quant and met all `VERDICT: PASS`; no fixes needed. Findings recorded as open questions in PROGRESS.md. |
| 5f.12 | Three reviewers ran `./gradlew test` at once in `pricer/`; two crashed in Gradle's test-results I/O (`EOFException`, `NoSuchFileException in-progress-results-generic.bin`), not in tests. | A shared `build/` dir can't take concurrent test runs. A solo `./gradlew test --rerun` passed (368/0/0/0). Run the suite once yourself before parallel reviews, or tell reviewers not to run Gradle concurrently. |

## 5g. Spec 001 amendment B — observation-window metadata check

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5g.1 | met-reviewer (spec 006 re-review): the loader ignored ADR 0005 window metadata, so an old 00–24 UTC file under a custom `pricer.data-dir` priced ~4 HDD/month too high. | Owner OK: loader requires both keys with `publish`'s rules; form only (no Java station registry); fixture default 0 / 0. |
| 5g.2 | Planner: `writeQuery` fixtures (7 loader tests) would also break or stop proving anything without metadata. | `writeQuery` defaults to 0 / 0 too (owner OK); no assertion changed. |
| 5g.3 | Matching Python's canonical-int rule (`-?[0-9]{1,2}` + `str(int(v)) == v`). | Java `0\|-?[1-9][0-9]?` accepts exactly the same set (rejects `+9`, `09`, `-0`, ` 9`). |
| 5g.4 | DuckDB `parquet_kv_metadata()` returns BLOBs; `CAST(.. AS VARCHAR)` turned `'` into the text `\x27`. | Test reader uses `decode()`; DuckDB 2.0.0.1 `KV_METADATA` writes the values correctly. |
| 5g.5 | Spec left the quote style and truncation marker open. | Single quotes like Python's `!r`; values over 40 characters cut by code point and marked `'...`. |

## 5h. Spec 006 amendment A — look-ahead guard

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5h.1 | quant + met (spec 006 re-review): an in-window `targetSeasonYear` let the priced season feed its own trend fit and burn. | Owner OK: reject with 400, not a warning (easy to ignore); target before the window allowed (no leakage); library unchanged (research use). |
| 5h.2 | Where to check: `first > last` lives in the library, after `load()`. | Guard runs after the season years are required and before `load()`, so an unknown city or < 10 seasons with an in-window target gets the look-ahead 400. With `first > last` the window is empty and the library's 400 follows as before. |
| 5h.3 | One existing test row (CALL 2001..2010, target 2001) became invalid. | Owner OK: input changed to 2000 (before the window); assertion unchanged. |
| 5h.4 | `assertMentionsNumber` ignores a number right after `.`, so "2001..2010" would miss 2010. | New test uses a digit-boundary helper; the "e.g. 2011" hint cannot satisfy it. |

## 5i. Spec 006 amendment B — `priceGbp` renamed `expectedPayoffGbp`

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5i.1 | quant (spec 006 re-review): `priceGbp` suggests a quotable price, but burn and normal are undiscounted expected payoffs with no risk loading. | Owner OK: rename the JSON field to `expectedPayoffGbp` (the index-distribution library's name). Clean break, no alias: localhost-only API, no outside clients, no version yet; CHANGELOG marks it breaking. |
| 5i.2 | Rename the library too (`BurnResult.burnPriceGbp`)? | No: "burn price" is the market term for the historical mean payoff, and the amendment is JSON-only. The library-side local `priceGbp` in `IndexDistributionAnalysis` and the README library snippet stay. |
| 5i.3 | Changing test keys could look like editing tests to pass. | Owner OK beforehand: key renames only, expected values and tolerances unchanged; a recursive `assertNoFieldAnywhere` (with its own `AssertNoFieldAnywhereTest` so it cannot pass vacuously) proves no `priceGbp` remains, including under `detrended`. Red run: 22 failures, all on the old key. |
| 5i.4 | code-reviewer round 1 blocked on PROGRESS and this log not yet updated (AC4). | Done in wrap-up; README "normal price" wording aligned too. |

## 5j. Spec 006 amendment C — settlement currency, trend t-stat, normal skewness

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5j.1 | Every amount was labelled GBP, but only London settles in GBP. | Owner: a configured `pricer.settlement-currency` map (default `london=GBP`) and a 404 for other cities, checked after the look-ahead guard and before `load()`. Only `GBP` is accepted while the amount fields are named `…Gbp`; a € city needs a field rename first. Bad values or keys fail at startup, so a typo cannot silently price nothing. |
| 5j.2 | How to bind a Map in the properties record with a default. | `@DefaultValue Map` gives an empty map when absent; `london=GBP` lives in `application.properties`; test classes add fixture cities through `@DynamicPropertySource` (map entries merge across sources). |
| 5j.3 | How to flag a noisy trend. | `slopeTStat` (slope / SE) and `slopeSignificant` (|t| ≥ 2): a documented rule of thumb, not a t critical value (2.31 at 10 seasons). With fewer than 3 seasons: not significant (quant). |
| 5j.4 | Review round 1: float equality. `m2 == 0.0` missed equal non-dyadic indices (456.1 × 9 → G1 = 1.21, next to sd = 0), and decimal linear means left SE ≈ 1e-15 (t = 7e14). | Skewness is empty when all inputs are exactly equal (the fit's own rule); SE ≤ 1e-12·|slope| counts as an exact trend. Both pinned by tests written first. |
| 5j.5 | Invalid city names (`../x`) now get their 404 from the currency check. | Accepted: same status, file still never read; the loader's own tests keep covering its name check. |

## 5k. Spec 007 — daily temperature simulation (seasonal OU)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5k.1 | The draft's AC2 tolerances (φ ±0.01, σ_m ±0.1) were only about 2 standard errors at 40 years, so a fixed seed had about a 25% chance of a false failure, and re-seeding is not allowed. | Planner question; owner: 4 standard errors computed in the test from the true parameters. Seed 42 fixed before the first run; it passed. |
| 5k.2 | The fit must skip missing days, but `DailyTemps.get` throws, and catching and ignoring it breaks the style guide. Building a `DailyTemps` per simulated path (a `HashMap` + `Map.copyOf`) is slow. | Owner approved two additions outside `model`: `DailyTemps.find` → `Optional`, and `SettlementIndex.indexHddDegC(contract, List<DailyTemp>)`, to which the old overload delegates, so the simulation uses the same settlement code by construction. |
| 5k.3 | The new overload made a bare `null` in an existing test ambiguous (javac: 引用不明确), so test-writer reported BLOCKED. | Owner: cast to `(DailyTemps) null` in that one test; same NPE and message check. |
| 5k.4 | Normal equations vs QR for the seasonal fit. | Householder QR on the n × 6 design: error grows with κ(X), not κ(X)²; the intercept and trend columns are correlated. Noise-free coefficients come back well within 1e-9. |
| 5k.5 | A noise-free history gives φ̂ as a ratio of 1e-15 rounding errors (possibly outside (−1, 1)). | Exact-fit rule like amendment C's: RMS(X) ≤ 1e-12 · RMS(T) → φ = 0, σ = 0, no autocorrelation. |
| 5k.6 | Statistics conventions. | Sample sd n − 1 (two-pass), 0.0 for one path (no NaN); mean exactly the common value when all paths agree; quantiles Hyndman–Fan type 7 (R/NumPy default); `StrictMath` for the harmonics. |
| 5k.7 | A test expected 3652 days for 1991–2000. | 2000 is a leap year (divisible by 400): 3653 days. Test corrected with owner OK; the code was right. |
| 5k.8 | 1M paths × 90 days with 1-dp rounding took 226 s (planner estimate 30–60 s). | The BigDecimal `divide` and second `valueOf` dominated. With Tmax = Tmin, (v + v)/2 = v exactly, so skip them: 60 s, bit-identical result. Unrounded: 8 s. A double fast path with a tie fallback is possible later. |

## 5l. Spec 006 amendment D — OU price in `POST /price`

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5l.1 | The draft's check order put the OU checks after the currency check, and also said "before the data is loaded": an unconfigured city would get a 404 before the OU 400, against AC5. | Planner finding, owner OK: terms → season years → look-ahead → OU checks → currency → load → library minimums → fit → simulate. Holds for an unconfigured city and for a configured city without a file. |
| 5l.2 | How should a fit shortfall (fewer than 1,095 days, a month with fewer than 20 residuals) reach the client? | It is a data problem, not a bad request: the fit's `IllegalArgumentException` is rethrown as `TemperatureDataException` with the library's message, so the existing handler gives 422. The fit runs outside `clientErrors`; the simulation stays inside it. |
| 5l.3 | Where does the variance ratio live? | A diagnostic, not a price, so a package-private `api/OuVarianceRatio`; the `model` library is unchanged. Computed as (sim/hist)² so tiny sds do not underflow. |
| 5l.4 | Existing tests: exact top-level field sets and two `PriceRequest` constructions broke with the new `ou` component. | Owner OK: the sets gain `"ou"`, the constructions a trailing `null`; nothing weakened. |
| 5l.5 | Quant BLOCKER: a season is labelled by its first accrual year, so a Nov–Mar hindcast at target `first − 1` ends inside the calendar fit window and fed its own Jan–Mar days into the fit. | Owner chose to trim rather than reject: the fit starts the day after the target's accrual end, reported in `fitFirstDay`. Season length ≤ 12 months, so `first − 1` is the only overlapping target; the quant re-review confirmed every other case. |
| 5l.6 | One path gave `stdErrorGbp` 0, which reads as exact. | Owner: minimum 2 paths; `paths` 1 moved to the rejected test cases with OK. |
| 5l.7 | The historical sd divides trend residuals by n − 1, biasing the ratio up by (n − 1)/(n − 2). | Owner: keep the ratio against the sd the normal price uses (as specified) and document the bias in the README. |

## 5m. London 1991–2024 published (2026-11-29)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5m.1 | After the year downloads finished, `data/processed` and `data/pricer` still held the 21 Nov 1991–2001 file, and the 1990-12-31 edge day was missing (the 09–09 Tmin window of 1 Jan 1991 starts on 31 Dec). | Reran `build` for 1991–2024: it skipped the files already present, fetched only the edge day (about 30 s in the queue), reprocessed and published. 12,419 rows as expected. |
| 5m.2 | Is the README's one-day Java contract check enough? | Compared every day instead: Java `ParquetTemperatureLoader` and the Python read agree bit for bit on all 12,419 rows. |
| 5m.3 | ERA5 Tmax peaks at 35.25 °C, below Heathrow's 40.2 °C (19 Jul 2022). | Expected grid smoothing of extremes; HDD depends on cold days, so the effect is small. The ERA5-vs-station bias check (PROGRESS Next) will quantify it. |

## 5n. First real London prices (2026-11-29)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5n.1 | Seasons 1991–2023, target 2024, Jan call K400: OU £346.61 vs burn £460.55, normal £464.90, detrended £463.76 / £468.59. Why so far below? | The OU seasonal mean has one all-year trend, +0.030 °C/yr, while January's own season trend is −0.0007 °C/yr (t −0.03). Extrapolated to 2024 it lowers the Jan index mean by about 12 °C·day (401.1 vs 413.1); a normal at the OU mean and sd reproduces £346, so the gap is the trend, not the simulation. Open: per-month or per-season trend (PROGRESS Open questions). |
| 5n.2 | Nov–Mar call K1800: OU £396.11 vs detrended normal £665.44; variance ratio 0.65. | Two effects: a lower mean (1,752 vs 1,765.3) and about two-thirds of the historical season variance, as the amendment D quant review predicted for a daily AR(1) (no year-to-year persistence). The flag worked as intended. Open: a slow component or yearly random effect. |
| 5n.3 | Is there an out-of-sample check? | January 2024 is in the data but outside the 1991–2023 fit: realised index 414.7 (payoff £294), against burn mean 413.1 and OU median 401.1. Both well within their spread; one season cannot decide between models. |
| 5n.4 | Does the OU fit look physically sane on the full record? | φ 0.778 (κ 0.25/day, anomalies fade in about 4 days), σ_m 1.46–1.85 °C with the winter maximum, residual lag-1 0.08: close to the met reviewer's 1991–2001 fit (φ 0.77, σ 1.4–2.0). |

## 5o. Spec 008 — walk-forward backtest (2026-11-30 to 2026-12-01)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5o.1 | Weather contracts have no arbitrage price; what is a "correct" price to test against? | None exists (incomplete market). Judge methods on many out-of-sample seasons instead: bias, 90% coverage and CRPS, with a paired CRPS difference against DETRENDED_NORMAL, which answers "is OU worse?" directly. |
| 5o.2 | The spec allowed one public addition to `model`, but the backtest also needed the normal CDF/PDF and `quantileType7`. | Owner chose to make both public (visibility only) rather than copy Cody's erfc into `backtest`: one code path. |
| 5o.3 | The OU fit window logic lives in `api/PriceService`, but `backtest` must not depend on `api`. | Duplicated the two-line window (`first-01-01..(y−1)-12-31`; the hindcast trim cannot apply since target ≥ first + 10) and pinned parity with `api/PriceServiceBacktestTest`. |
| 5o.4 | How to run on real data without an endpoint or committing data? | `LondonBacktestRunner` in the test source set plus a `JavaExec` task `runLondonBacktest` (working dir = repo root, like `bootRun`); `./gradlew test` never reads `data/`. |
| 5o.5 | The look-ahead test compared whole `Forecast` records, but a `Forecast` also holds its scores, which must change with the realised index. | Owner approved a test fix: compare payoff, mean, sd, q05, q95 bit for bit and assert the CRPS changes. Stricter, not weaker. |
| 5o.6 | Quant review: is 90% the right coverage yardstick? | Not for small-sample methods: a type-7 5–95% range of n past values covers 0.9(n−1)/(n+1) on average (about 0.81 over this walk), plug-in normal about 0.87. README states these, and that a 24-target coverage has sd ≈ 0.06. |
| 5o.7 | London result: does the backtest confirm the OU Jan weakness from 5n.1? | No. Over 24 Januaries OU has the best mean CRPS (paired −2.35 ± 1.41, inconclusive). On Nov–Mar all methods are within 3%; OU's coverage 0.74 (misses mostly cold winters) is the one sign of the variance shortfall. Caution: the OU questions were raised on the same years. |
| 5o.8 | The test-result script still pointed at the removed `../wdp-007` worktree and reported the old 608 count. | Noticed because the count did not move after adding tests; fixed the path. Lesson: check that a test count changes when tests are added. |

## 5p. Hexagonal architecture adopted (2026-12-02)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5p.1 | The owner wants all future Spring Boot work to follow their hexagonal rules document. Is a markdown file enough? | No: a document is read, not enforced. Three parts: the rules in `docs/architecture.md` with ADR 0006, AGENTS.md and the `code-reviewer` agent pointing at them, and an ArchUnit test (spec 009a) so `./gradlew test` fails on a breach. |
| 5p.2 | How far is `main` from the rules? | The core (`index`, `contract`, `model`, `backtest`) is already framework-free, with no system clock and only seeded randomness. 12 breaches, all in `api`/`data`. The worst is that `PriceService` catches the adapter's `CityFileNotFoundException` (D1) and takes and returns web DTOs (AP2, AP3). Listed in ADR 0006. |
| 5p.3 | The rules were written for a database-backed service. | The owner accepted 7 recommendations (8 deviations in ADR 0006, which adds the testing one): feature sub-packages under `domain`; no unit value objects (units stay in names); static analysis classes as domain services; IAE/NPE allowed for bad arguments with a `PricerException` base; Bean Validation and `ProblemDetail` deferred to an API-change spec, because both change the public error behaviour; one Gradle module. Testing stays as `java-style.md` says (no Mockito or `@WebMvcTest`). |
| 5p.4 | Fixes to the rules document itself. | The ArchUnit example would fail on any service without every listed adapter: added `withOptionalLayers(true)`. Spring Boot 4 ships Jackson 3 under `tools.jackson..`, which the framework-free rule missed. Added rules the text required but nothing checked: an application layer free of framework code apart from `@Service`/`@Transactional`, no no-argument `now()` or unseeded randomness in the core, `adapter.out` not calling `port.in`, adapters not importing `config`. Replaced the diagram lost in export. Review round 1 caught a duplicated `@ArchTest` in the new snippet, which would not compile; fixed, and the clock rule widened to `ZonedDateTime`, `OffsetDateTime`, `Clock.system*` and `System.currentTimeMillis`. |
| 5p.5 | Where does `PricerApplication` go? `config` looks natural. | The root package. `@SpringBootApplication` scans its own package and below, so in `config` it would find no adapter or service. Added to the doc's Allowed exceptions. |
| 5p.6 | Migrating in one change or in steps? | Phase 0 is this documentation. Spec 009a covers the package moves and ArchUnit, with no logic change. Spec 009b covers the ports and use case, and moves the OU fit window into the domain, which ends the copy noted in 5o.3. Until then, a reviewer does not block a change for a listed breach it did not add. |

## 5q. Spec 009a — hexagonal package layout and ArchitectureTest (2026-12-02)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5q.1 | Where do `PriceService`, `TemperatureSource` and the configuration classes go in a moves-only change? | `adapter.in.web` for now (owner). `PriceService` takes web DTOs and reads `PricerProperties`; in `application` or `config` it would add breaches and a web↔config cycle. ADR 0006 Migration amended: `application`, `config` and the other half of D5 come in 009b. |
| 5q.2 | `archunit-junit5` or the core library? | Core library 1.5.1, rules run from plain JUnit `@Test` methods: no second JUnit Platform engine that has to match JUnit 6.1. Its one transitive dependency, `slf4j-api`, is managed by the Boot BOM. |
| 5q.3 | What is "red" for an architecture test before the moves? | Without `allowEmptyShould`, a rule that matches no classes fails ("failed to check any classes"). Before the moves the 5 production rules and the layout check failed (6), and the 6 fixture tests passed. The same setting keeps the rules from going vacuous after a later rename. |
| 5q.4 | How to prove the moves changed nothing? | Same 706 test names (multiset compare of the XML results before and after; 693 unique because parameterized names repeat); a line filter on `git diff -M main` leaving only three `@throws` package references and their re-wrap; `POST /price` byte-identical; `runLondonBacktest` identical apart from a log timestamp. |
| 5q.5 | Types that shared a package needed no import: after `TemperatureDataException` moved to `domain.exception`, `DailyTemp`, `DailyTemps`, `HddIndex` and two tests no longer compiled. | The move script adds the import where the type is used in the old package. Only import lines change. |
| 5q.6 | Two fixture files (`archfixture/.../adapter/out/...`) were never committed, although the tests passed locally. | `.gitignore` had a bare `out/` (for IntelliJ output), which ignores every folder named `out`. `git mv` of tracked files hid the problem for the production code; any new outbound-adapter file would have been silently dropped and CI would not compile. Anchored to `/out/` and `/pricer/out/`. Lesson: after adding files, check `git status --ignored` for the source tree. |
| 5q.7 | Comments and Javadoc that still describe the old layers (for example "lives in the API layer" on `OuVarianceRatio`). | Left as they are: the spec allows package/import changes only. 009b rewrites those classes and their Javadoc. |

## 5r. Spec 009b — hexagonal ports, use case and configuration (2026-12-02)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5r.1 | Spec 006 fixes the order of checks; moving `PriceService` apart could reorder them. | Format checks (body, required fields, contract terms, season years) stay first, in `PriceWebMapper`; the command and `OuOptions` only reject nulls, so no range check runs before the look-ahead guard; the seed stays optional in the command so "missing required field: ou.seed" keeps its place after look-ahead and the target check. A 17-case error matrix recorded on main (status + body) is byte-identical after. |
| 5r.2 | The spec put the OU limits on the service with aliases in `OuRequest`, but a web alias pointing at `application.service` breaks A8 (it only passes because javac inlines constants). | Owner: the limits live on the inbound port `PriceContractUseCase`, which the web adapter may use. |
| 5r.3 | `PricerApplicationConfigTest` could not move to `config` with import changes only (it uses package-private web test helpers, and tests `/health`). | Owner: it stays in `adapter.in.web`; only `SettlementCurrencyConfigTest` moved. |
| 5r.4 | Where does the 404 for an invalid name or missing file come from now? | `ParquetTemperatureSource` translates the loader's errors (OUT6), so the core no longer imports the adapter's `CityFileNotFoundException` (breach 1). Matrix case 17 (`atlantis`, configured, no file) checks it over HTTP; case 13 (`../x`) is rejected earlier by the currency check. A fake `TemperatureSource` that throws `IllegalArgumentException` now yields 500, not 404; no test relied on that. |
| 5r.5 | Red tests need the new types to compile. | Stubs (complete port records and interface; methods throwing `UnsupportedOperationException`) were written before the test-writer, so 76 tests failed on assertions, not compilation. Red was not committed; each implementation commit carried its own tests. |
| 5r.6 | A new test expected the span -2147483647..2147483646 to be 4294967295 years. | Off by one in the test (the span is 4294967294, as the old API also says). Owner approved fixing the expected number only. |
| 5r.7 | Known small deviations kept. | `OuVarianceRatio.ratio` still returns a nullable `Double` (the result record holds an `OptionalDouble`); the mapper's season-order `IllegalStateException` now fires after the OU run instead of before it (cannot happen today). Review round 1 (code PASS, quant PASS): the port's Javadoc now states its error contract (the gap behind 5r.4), comments say why `OuFitWindow.of` cannot throw at its two call sites, and the `ArchitectureTest` Javadoc names A1–A10. Later: move the OU limit checks out of the service into the domain (AP5) when the OU API is next touched. |

## 5s. Spec 006 amendment E — `POST /backtest` (2026-12-02 to 2026-12-03)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5s.1 | How to bound a synchronous backtest request? | Owner: `paths × targets ≤ 500,000` (checked in long), plus /price's 2..200,000 paths and 100-year fit cap (aliases of `PriceContractUseCase`'s constants). Without `ou` there is no cap: the run stops at the first season without data. |
| 5s.2 | The 400s must come before any data are read, with the library's messages. | Owner: a public `WalkForwardBacktest.checkArguments` holding `run`'s data-free checks verbatim; `run` calls it, so there is one source of truth. |
| 5s.3 | Two services need the same currency check and two mappers the same contract terms. | Extracted `SettlementCurrencies` (application; AP9 forbids one service calling another) and `ContractTermsRequest`/`ContractTermsMapper` (web) in their own green commits, guarded by the /price 17-case matrix (byte-identical after). |
| 5s.4 | Over HTTP, London Nov–Mar took 63.6 s against 25 s for the Gradle runner. | Not the endpoint: `bootRun` starts the JVM with `-XX:TieredStopAtLevel=1` (Spring Boot's optimized launch), which skips the C2 compiler. From `java -jar` the same request took 29.9 s (Jan 9.8 s). README and the amendment say so; the budget keeps the jar case near 30 s. |
| 5s.6 | Review round 1 (code PASS): wrapping the whole `WalkForwardBacktest.run` in `clientErrors` turns an internal IAE into a 400. | Kept, as the amendment and plan say and as `/price` does (its service wraps every library run). After `checkArguments` no client-caused IAE is known inside `run`, so this only decides how a future library bug is reported; revisit with `/price` if the policy changes. The budget and fit-year checks join /price's OU limit checks on the "move to the domain (AP5)" list (5r.7). HTTP tests prove AC5's ordering (400 not 404 for an unconfigured city); the service tests prove "source never read" directly. |
| 5s.5 | Is the served backtest the library's? | Endpoint tests compare every JSON number with a direct `WalkForwardBacktest.run`; the London HTTP run reproduces the spec 008 tables to the printed digits for both contracts. |

## 5t. Spec 007 amendment A — OU yearly random effect (2026-12-03)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5t.1 | The two OU questions from the first London prices. | Owner, with the backtest as evidence: the Jan trend question is closed without change (OU had the best Jan CRPS over 24 targets); the Nov–Mar variance shortfall gets a model fix, a yearly random effect, rather than a warning only or a slow second AR component. |
| 5t.2 | How to size U without tuning on backtest scores? | Method of moments per contract on the fit window: observed variance of the season-mean deseasonalised temperature minus the exact AR(1)-implied variance of that mean (O(n) covariance recursion with the stationary start the simulation uses). Never chosen by score. |
| 5t.3 | The spec's null test ("σ̂_U ≤ 0.3 °C when the truth is 0") would fail by chance ~40% (Jan) or ~12% (Nov–Mar) of the time. | Owner: Nov–Mar with σ̂_U² ≤ 3·SE(observed variance), SE from the true model. Both recovery tests passed on their first run with seeds fixed beforehand. |
| 5t.4 | Noise-free data gave σ_U ≈ 1e-15, breaking bit-identity. | Owner: an exact-fit rule mirroring `OuModelFit`'s, so rounding-level spread gives exactly 0. |
| 5t.5 | Keeping today's OU numbers when there is no effect. | U comes from a second `L64X128MixRandom(~seed)` created only when σ_U > 0; the X stream is untouched. London Jan (σ_U 0) and all 9-season cases price exactly as before; the `/price` OK response differs only by the new `yearlyEffect` field. |
| 5t.6 | Result on London. | Nov–Mar σ_U 0.49 °C, ratio 0.65 → 1.01 (near-identity in-sample), OU 2024 £396 → £573. Out of sample: Nov–Mar coverage 0.74 → 0.78, CRPS 81.99 → 80.86, paired −1.09 → −2.23 ± 7.35 (still within noise); Jan unchanged. Modest, in the expected direction; the in-sample caution stands because the question came from these years. |
| 5t.7 | Review round 1 (code PASS, quant PASS). | Code: the AC7 wiring tests now also assert σ_U > 0 (strengthens only). Quant reproduced σ_U in Python from the parquet file (Nov–Mar 0.48648, Jan 0) and the £573 price from the sd change, confirmed the estimator, the O(n) recursion and the test bounds, and asked for σ_U's uncertainty (±1 SE ≈ 0.26–0.64 °C, about ±£60–70 on the price) and "within noise" outside the log; both added to README, spec and PROGRESS. |

## 5u. Spec 006 amendment F — `GET /cities` (2026-12-06)

| # | Difficulty / question | Resolution and rationale |
| --- | --- | --- |
| 5u.1 | Why a cities endpoint now? | The AI portfolio plan (gap analysis of 16 UK/HK AI-engineer ads) starts with an MCP server; its `list_cities` tool needs valid cities and date ranges before calling `/price` or `/backtest`. Owner chose a pricer endpoint over reading config in the MCP server. |
| 5u.2 | The spec said an empty `DailyTemps` cannot exist. | Wrong: the loader loads a zero-row file as an empty series (pinned by existing tests). Owner chose: `firstDay()`/`lastDay()` throw `NoSuchElementException` on empty, and `/cities` reports it as `data_error`; no existing test changed. |
| 5u.3 | Leaking internals. | The service catches by type and never reads messages; the DTO has no message field. A bad file's detail stays available through `/price` (422). |
| 5u.4 | A test context without any configured city. | `@SpringBootTest(properties = "spring.config.name=no-such-config")` keeps `application.properties` (london=GBP) out; a precondition test asserts the empty map. |
| 5u.5 | 405 for `POST /cities`. | Already mapped by the existing handler's Spring-error path (as `GET /price` shows); no handler change. |

## 6. Workflow lessons

- **Tests first, always.** A red commit precedes every implementation; tests are never weakened. Reviews only ever added tests.
- **Independent review pays off.** Every spec's review found real defects: overflow and non-finite inputs (001); zip handling, grid-line flips and silent NaN padding (002); the tie-rounding bias (003).
- **Spec changes need the user's explicit approval**, even when made to fix a review blocker; record the approval in the spec and PROGRESS.md.
- **Measure before answering.** Disk space, queue time and the duplicate zip were all settled from file sizes, timestamps and value comparisons, not estimates.
- **Long-running external work belongs in the user's terminal**, restartable and idempotent (skip existing files, temp file + atomic rename).
- **Commits and pushes need approval**; a rejected tool call is a "no" until the user says otherwise.
- **Planner output is machine-checkable (2026-11-25).** Like the reviewers' VERDICT line, the planner now starts with `PLAN: READY` or `PLAN: QUESTIONS (n)`; `/new-feature` step 2 stops on questions (or a missing line). The planner also reads CLAUDE.md, the ADRs and PROGRESS open questions, maps each test to an acceptance criterion, flags changes to existing tests (owner OK), names the reviewers needed and flags new dependencies. Project copy only: the `~/.claude/agents/planner.md` copy is generic and stays as it was.
- **Test files are named by behaviour, not origin (2026-11-26).** Review follow-up tests used to land in files named after the review (`test_review_fixes.py`, `test_download_review.py`, `PriceEndpointReviewFollowUpsTest.java`), so a module's tests were spread over several files. They were moved verbatim into their module test files (style guides, PR #22); the shared helper `valid_processed_file` went to `tests/synth.py`, and the static `linear_field` became `static_linear_field` (clash with the time-axis version). Proof of a pure move: collected pytest ids (462) and Java method names identical before and after, and every moved block AST-equal to `main` except the helper's new docstring and types. Provenance stays in git history; new review follow-ups go into the module's own test file.
- **Error tests check the message (2026-11-26).** 43 Java `assertThrows` and 16 Python `pytest.raises` that checked only the exception type now also assert the message names the field, value, date, city or path (substring quoted from the production message). No production message needed changing. Proof the checks bite: 5 Java expectations and 1 Python expectation deliberately broken, each failed. Exempt by decision: messages we do not write: the JDK `UnsupportedOperationException` in `BurnAnalysisTest` (immutable list), 4 interpreter `TypeError`s for missing keyword arguments in `test_observation_windows.py`, and 3 `RuntimeError`s in `test_synth.py` that test the test fake.

## 7. Decision index

| Decision | Where |
| --- | --- |
| Hardwood Parquet reader; Snappy only from data-prep | [ADR 0001](decisions/0001-parquet-reader.md), spec 001 |
| Full-precision index; rounding is a contract term | spec 001, [ADR 0004](decisions/0004-settlement-rounding-daily-hdd.md) |
| `mx2t`/`mn2t`, day = D 01:00..D+1 00:00 UTC | [ADR 0002](decisions/0002-daily-tmax-tmin-source.md) (hour alignment superseded) |
| Per-station observation windows; London 09–09 UTC; edge-day files; midpoint when Tmin > Tmax under touching windows | spec 002 amendment B, [ADR 0005](decisions/0005-per-station-observation-windows.md) |
| Bilinear to the station; nearest land cell; zero-weight cells ignored | [ADR 0003](decisions/0003-city-value-at-settlement-station.md) |
| raw / processed / pricer folders with validating publish | spec 002 |
| Zip downloads merged per GRIB step type (option A) | spec 002 (amended) |
| Range check (−90..60 °C) in the Java loader only | spec 001 amendment A |
| Manual Python→Java contract check | spec 002, README |
| Daily-HDD half-up rounding in exact decimal | spec 003 (amended), [ADR 0004](decisions/0004-settlement-rounding-daily-hdd.md) |
| Season label = first accrual year; no detrending yet | spec 003 |
| One Copernicus download at a time | PROGRESS.md |
| Normal index-distribution pricing; in-house Cody erfc; min 5 / 10 seasons | spec 005 |
| REST endpoint: Spring Boot via Gradle platform; all methods in one call; localhost only | spec 006 |
| Daily seasonal OU: K = 2 harmonics, monthly σ, stationary start, QR fit, seeded `L64X128MixRandom` | spec 007 |
| OU price in the API: nested `ou`, paths 2..200,000, calendar-year fit window (≤ 100 y, trimmed after a year-crossing hindcast), fit shortfall 422, variance ratio 0.8–1.2 flag | spec 006 amendment D |
| Hexagonal architecture for `pricer/`, with 8 deviations; migration in specs 009a/009b | [ADR 0006](decisions/0006-hexagonal-architecture.md), `docs/architecture.md` |
| Use case `PriceContractUseCase` (OU limits on the port), Spring-free service as a `@Bean`, names `TemperatureSource`/`CityNotFoundException`/`InvalidRequestException` kept, one `OuFitWindow` | spec 009b, ADR 0006 |
| `POST /backtest`: budget `paths × targets ≤ 500,000`, per-method arrays, `checkArguments` before the load, per-target detail always | spec 006 amendment E |
| `GET /cities`: data range or reason per configured city, one bad file marks only itself, empty series is `data_error` | spec 006 amendment F |
| OU yearly random effect, always on, σ_U by method of moments per contract (≥ 10 seasons, exact-fit rule), U from a `~seed` generator; per-month trend rejected | spec 007 amendment A |

## 8. Still open

- Rerun the London build (1995–2023 plus two edge-day requests) and republish with the
  09–09 windows; then the real burn and detrended burn on 1991–2023.
- Paris, Amsterdam, Essen: add to `stations.toml` with confirmed coordinates (windows
  6/−6, 0/0, 0/0); for a long Essen history check the older DWD observation day.

- Finish the 1991–2024 London download; then the full burn on 1991–2023 seasons.
- Live 3-year Copernicus test request (scratchpad `probe_multiyear.py`, owner's terminal)
  pending; it confirms the 3-year cap of spec 002 amendment A.
- Leap-day policy; optional daily-mean rounding target; look-ahead guard.
- ERA5-vs-station bias analysis before real pricing.
- Units guard beyond the range check (winter-only °F files pass; see 2.14).
