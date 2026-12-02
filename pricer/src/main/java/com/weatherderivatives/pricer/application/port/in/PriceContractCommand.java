package com.weatherderivatives.pricer.application.port.in;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Input of {@link PriceContractUseCase}. Only nulls are rejected here: the use case checks the
 * rules in the order spec 006 fixes (look-ahead first, then the OU options), so no range check may
 * run earlier.
 *
 * @param city city name, e.g. {@code london}
 * @param contract the contract terms
 * @param firstSeasonYear first season (inclusive)
 * @param lastSeasonYear last season (inclusive)
 * @param targetSeasonYear the season to price with detrending; empty means no detrended results
 * @param ou OU simulation options; empty means no OU result
 */
public record PriceContractCommand(
    String city,
    HddContract contract,
    int firstSeasonYear,
    int lastSeasonYear,
    OptionalInt targetSeasonYear,
    Optional<OuOptions> ou) {

  /**
   * Checks for nulls.
   *
   * @throws NullPointerException if any reference component is null (names it)
   */
  public PriceContractCommand {
    Objects.requireNonNull(city, "city");
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(targetSeasonYear, "targetSeasonYear");
    Objects.requireNonNull(ou, "ou");
  }

  /**
   * OU simulation options as requested. The seed stays optional so the use case can report a
   * missing seed in its place in the order of checks; a price is never simulated without one.
   *
   * @param paths number of Monte Carlo paths; empty means {@link
   *     PriceContractUseCase#DEFAULT_OU_PATHS}
   * @param seed random seed; required by the use case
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
