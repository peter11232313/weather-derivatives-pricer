package com.weatherderivatives.pricer.application.port.in;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Input of {@link RunBacktestUseCase}. Only nulls are rejected here: the use case checks the rules
 * in the order amendment E fixes, so no range check may run earlier.
 *
 * @param city city name, e.g. {@code london}
 * @param contract the contract terms
 * @param firstSeasonYear first training season of every target (expanding window)
 * @param firstTargetSeasonYear first target season
 * @param lastTargetSeasonYear last target season
 * @param ou OU options; empty means the four season-based methods only
 */
public record RunBacktestCommand(
    String city,
    HddContract contract,
    int firstSeasonYear,
    int firstTargetSeasonYear,
    int lastTargetSeasonYear,
    Optional<OuOptions> ou) {

  /**
   * Checks for nulls.
   *
   * @throws NullPointerException if a reference component is null (names it)
   */
  public RunBacktestCommand {
    Objects.requireNonNull(city, "city");
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(ou, "ou");
  }

  /**
   * OU options as requested. The seed stays optional so the use case can report a missing seed in
   * its place in the order of checks; no target is simulated without one.
   *
   * @param paths paths per target; empty means {@link RunBacktestUseCase#DEFAULT_BACKTEST_OU_PATHS}
   * @param seed base seed (target y uses {@code seed + y}); required by the use case
   */
  public record OuOptions(OptionalInt paths, OptionalLong seed) {

    /**
     * Checks for nulls.
     *
     * @throws NullPointerException if a component is null (names it)
     */
    public OuOptions {
      Objects.requireNonNull(paths, "paths");
      Objects.requireNonNull(seed, "seed");
    }
  }
}
