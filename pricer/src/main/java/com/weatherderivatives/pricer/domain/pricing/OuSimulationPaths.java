package com.weatherderivatives.pricer.domain.pricing;

import java.util.Objects;

/**
 * The output of {@link OuSimulation#simulate}: the summary result and every path's settlement
 * index, sorted ascending (spec 008).
 */
public final class OuSimulationPaths {

  private final OuSimulationResult result;
  private final double[] sortedIndexHddDegC;

  OuSimulationPaths(OuSimulationResult result, double[] sortedIndexHddDegC) {
    this.result = Objects.requireNonNull(result, "result");
    this.sortedIndexHddDegC = Objects.requireNonNull(sortedIndexHddDegC, "sortedIndexHddDegC");
  }

  /**
   * Returns the summary statistics, equal to {@link OuSimulation#price} with the same arguments.
   *
   * @return the summary result
   */
  public OuSimulationResult result() {
    return result;
  }

  /**
   * Returns the simulated settlement indices, one per path, in ascending order.
   *
   * @return a fresh copy (length = paths), °C·day
   */
  public double[] sortedIndexHddDegC() {
    return sortedIndexHddDegC.clone();
  }
}
