package com.weatherderivatives.pricer.domain.backtest;

/**
 * One method's forecast of one target season, and its scores against the realised index.
 *
 * @param expectedPayoffGbp predicted expected payoff, GBP
 * @param meanIndexHddDegC predicted mean of the settlement index, °C·day
 * @param sdIndexHddDegC predicted standard deviation of the index, °C·day, ≥ 0
 * @param indexQ05HddDegC predicted 5% quantile of the index, °C·day
 * @param indexQ95HddDegC predicted 95% quantile of the index, °C·day, ≥ the 5% quantile
 * @param crpsHddDegC continuous ranked probability score of the index forecast, °C·day, ≥ 0
 * @param inside90 whether the realised index is in [q05, q95]
 */
public record Forecast(
    double expectedPayoffGbp,
    double meanIndexHddDegC,
    double sdIndexHddDegC,
    double indexQ05HddDegC,
    double indexQ95HddDegC,
    double crpsHddDegC,
    boolean inside90) {

  /**
   * Validates the forecast.
   *
   * @throws IllegalArgumentException if a value is not finite, the sd or CRPS is negative, or the
   *     5% quantile is above the 95% one (names the field and the value)
   */
  public Forecast {
    requireFinite(expectedPayoffGbp, "expectedPayoffGbp");
    requireFinite(meanIndexHddDegC, "meanIndexHddDegC");
    requireFinite(sdIndexHddDegC, "sdIndexHddDegC");
    requireFinite(indexQ05HddDegC, "indexQ05HddDegC");
    requireFinite(indexQ95HddDegC, "indexQ95HddDegC");
    requireFinite(crpsHddDegC, "crpsHddDegC");
    requireNonNegative(sdIndexHddDegC, "sdIndexHddDegC");
    requireNonNegative(crpsHddDegC, "crpsHddDegC");
    if (indexQ05HddDegC > indexQ95HddDegC) {
      throw new IllegalArgumentException(
          "indexQ05HddDegC "
              + indexQ05HddDegC
              + " must not be above indexQ95HddDegC "
              + indexQ95HddDegC);
    }
  }

  private static void requireFinite(double value, String name) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(name + " must be finite but was " + value);
    }
  }

  private static void requireNonNegative(double value, String name) {
    if (value < 0) {
      throw new IllegalArgumentException(name + " must be >= 0 but was " + value);
    }
  }
}
