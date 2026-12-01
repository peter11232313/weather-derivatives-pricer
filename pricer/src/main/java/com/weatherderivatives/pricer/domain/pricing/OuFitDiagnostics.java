package com.weatherderivatives.pricer.domain.pricing;

import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Diagnostics of an OU model fit (spec 007).
 *
 * @param dayCount days in the fit window that had data
 * @param pairCount pairs of consecutive days the AR(1) coefficient was fitted on ({@code dayCount}
 *     minus the number of gap-free runs)
 * @param residualLag1Autocorrelation lag-1 autocorrelation of the AR(1) residuals over consecutive
 *     residuals; near 0 if the AR(1) captures the day-to-day persistence. Empty when the residuals
 *     have no spread (an exactly seasonal history) or no two residuals are consecutive
 */
public record OuFitDiagnostics(
    int dayCount, int pairCount, OptionalDouble residualLag1Autocorrelation) {

  /**
   * Validates the counts.
   *
   * @throws NullPointerException if {@code residualLag1Autocorrelation} is null
   * @throws IllegalArgumentException if a count is negative (names it and its value)
   */
  public OuFitDiagnostics {
    Objects.requireNonNull(residualLag1Autocorrelation, "residualLag1Autocorrelation");
    if (dayCount < 0) {
      throw new IllegalArgumentException("dayCount must be >= 0 but was " + dayCount);
    }
    if (pairCount < 0) {
      throw new IllegalArgumentException("pairCount must be >= 0 but was " + pairCount);
    }
  }
}
