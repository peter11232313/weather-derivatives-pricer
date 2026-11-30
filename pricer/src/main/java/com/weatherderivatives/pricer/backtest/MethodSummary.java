package com.weatherderivatives.pricer.backtest;

import java.util.OptionalDouble;

/**
 * One method's scores over all targets of a backtest. Each standard error is sd (n − 1) / √n of the
 * per-target values, and empty for a single target. The targets' training windows overlap, so the
 * values are not independent: read a difference below about two standard errors as inconclusive.
 *
 * @param targetCount number of targets n
 * @param payoffBiasGbp mean of (predicted expected payoff − realised payoff), GBP
 * @param payoffBiasStdErrorGbp standard error of the payoff bias, GBP
 * @param payoffRmseGbp root mean square payoff error, GBP
 * @param indexBiasHddDegC mean of (predicted mean index − realised index), °C·day
 * @param indexBiasStdErrorHddDegC standard error of the index bias, °C·day
 * @param insideCount targets whose realised index is inside the 5–95% interval
 * @param meanCrpsHddDegC mean CRPS, °C·day; lower is better
 * @param pairedCrpsDiffHddDegC mean of (this method's CRPS − {@link Method#DETRENDED_NORMAL}'s),
 *     °C·day; positive means worse than the reference
 * @param pairedCrpsDiffStdErrorHddDegC standard error of the paired difference, °C·day
 */
public record MethodSummary(
    int targetCount,
    double payoffBiasGbp,
    OptionalDouble payoffBiasStdErrorGbp,
    double payoffRmseGbp,
    double indexBiasHddDegC,
    OptionalDouble indexBiasStdErrorHddDegC,
    int insideCount,
    double meanCrpsHddDegC,
    double pairedCrpsDiffHddDegC,
    OptionalDouble pairedCrpsDiffStdErrorHddDegC) {

  /**
   * Returns the fraction of targets inside the 5–95% interval; about 0.90 for a calibrated method.
   *
   * @return insideCount / targetCount
   */
  public double coverage90() {
    return (double) insideCount / targetCount;
  }
}
