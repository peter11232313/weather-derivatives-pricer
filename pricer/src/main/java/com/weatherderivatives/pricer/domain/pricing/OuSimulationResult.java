package com.weatherderivatives.pricer.domain.pricing;

/**
 * Result of a Monte Carlo price under the daily OU model (spec 007). Amounts are undiscounted
 * expectations under the fitted model, with no risk loading.
 *
 * <p>Standard deviations are sample ones (n − 1, two-pass); with one path they are undefined and
 * reported as 0.0. Quantiles are Hyndman–Fan type 7 (linear interpolation between order statistics,
 * the R and NumPy default).
 *
 * @param expectedPayoffGbp mean payoff over the paths, GBP
 * @param stdErrorGbp Monte Carlo standard error of {@code expectedPayoffGbp}, {@code
 *     payoffStdDevGbp / √paths}, GBP
 * @param payoffStdDevGbp sample standard deviation of the payoff, GBP
 * @param minPayoffGbp smallest path payoff, GBP
 * @param maxPayoffGbp largest path payoff, GBP
 * @param meanIndexHddDegC mean settlement index over the paths, °C·day
 * @param sdIndexHddDegC sample standard deviation of the settlement index, °C·day
 * @param indexQ05HddDegC 5% quantile of the settlement index, °C·day
 * @param indexQ50HddDegC median settlement index, °C·day
 * @param indexQ95HddDegC 95% quantile of the settlement index, °C·day
 * @param accrualDays number of simulated accrual days in the target season
 * @param targetSeasonYear year of the target season's first accrual day
 * @param paths number of simulated paths
 * @param seed the generator seed the paths were drawn with
 */
public record OuSimulationResult(
    double expectedPayoffGbp,
    double stdErrorGbp,
    double payoffStdDevGbp,
    double minPayoffGbp,
    double maxPayoffGbp,
    double meanIndexHddDegC,
    double sdIndexHddDegC,
    double indexQ05HddDegC,
    double indexQ50HddDegC,
    double indexQ95HddDegC,
    int accrualDays,
    int targetSeasonYear,
    int paths,
    long seed) {

  /**
   * Validates the counts.
   *
   * @throws IllegalArgumentException if {@code paths} or {@code accrualDays} is below 1 (names it
   *     and its value)
   */
  public OuSimulationResult {
    if (paths < 1) {
      throw new IllegalArgumentException("paths must be >= 1 but was " + paths);
    }
    if (accrualDays < 1) {
      throw new IllegalArgumentException("accrualDays must be >= 1 but was " + accrualDays);
    }
  }
}
