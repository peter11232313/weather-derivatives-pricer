package com.weatherderivatives.pricer.domain.pricing;

import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * A fitted daily temperature model (spec 007): {@code T_t = S(t) + X_t}, {@code X_t = φ·X_{t−1} +
 * σ_m(t)·ε_t}, {@code ε_t} i.i.d. N(0, 1). This is the exact daily discretisation of an
 * Ornstein–Uhlenbeck process with mean-reversion speed {@code κ = −ln φ} per day.
 *
 * <p>Built by {@link OuModelFit#fit}; the constructor is public so a model can also be written down
 * directly (e.g. to price under stated parameters).
 *
 * @param seasonal the seasonal mean {@code S(t)}
 * @param lastDay last day of the fit window
 * @param ar1Phi AR(1) coefficient φ, in (−1, 1) so the process is stationary
 * @param monthlySigmaC residual standard deviation σ_m per calendar month in °C, January first (12
 *     entries; stored as an unmodifiable copy)
 * @param diagnostics fit diagnostics
 */
public record OuModel(
    SeasonalMean seasonal,
    LocalDate lastDay,
    double ar1Phi,
    List<Double> monthlySigmaC,
    OuFitDiagnostics diagnostics) {

  /**
   * Validates and copies the components.
   *
   * @throws NullPointerException if a component or σ entry is null (names the field)
   * @throws IllegalArgumentException if {@code ar1Phi} is not finite or not in (−1, 1), {@code
   *     monthlySigmaC} does not have 12 entries or has a negative or non-finite one, {@code
   *     lastDay} is before {@code seasonal.firstDay()}, or {@code diagnostics.pairCount()} exceeds
   *     {@code dayCount()}; each message names the field and value
   */
  public OuModel {
    Objects.requireNonNull(seasonal, "seasonal");
    Objects.requireNonNull(lastDay, "lastDay");
    Objects.requireNonNull(monthlySigmaC, "monthlySigmaC");
    Objects.requireNonNull(diagnostics, "diagnostics");
    if (!(ar1Phi > -1.0 && ar1Phi < 1.0)) {
      throw new IllegalArgumentException("ar1Phi must be finite and in (-1, 1) but was " + ar1Phi);
    }
    monthlySigmaC = List.copyOf(monthlySigmaC);
    if (monthlySigmaC.size() != 12) {
      throw new IllegalArgumentException(
          "monthlySigmaC must have 12 entries but had " + monthlySigmaC.size());
    }
    for (Month month : Month.values()) {
      double sigmaC = monthlySigmaC.get(month.ordinal());
      if (!Double.isFinite(sigmaC) || sigmaC < 0) {
        throw new IllegalArgumentException(
            "monthlySigmaC for " + month + " must be finite and >= 0 but was " + sigmaC);
      }
    }
    if (lastDay.isBefore(seasonal.firstDay())) {
      throw new IllegalArgumentException(
          "lastDay " + lastDay + " is before firstDay " + seasonal.firstDay());
    }
    if (diagnostics.pairCount() > diagnostics.dayCount()) {
      throw new IllegalArgumentException(
          "diagnostics pairCount "
              + diagnostics.pairCount()
              + " exceeds dayCount "
              + diagnostics.dayCount());
    }
  }

  /**
   * Returns the residual standard deviation for a calendar month.
   *
   * @param month the month
   * @return σ_m in °C
   * @throws NullPointerException if {@code month} is null
   */
  public double sigmaC(Month month) {
    Objects.requireNonNull(month, "month");
    return monthlySigmaC.get(month.ordinal());
  }

  /**
   * Returns the OU mean-reversion speed {@code κ = −ln φ}.
   *
   * @return κ per day, or empty when {@code φ ≤ 0} (no OU process has that daily coefficient)
   */
  public OptionalDouble meanReversionPerDay() {
    return ar1Phi > 0 ? OptionalDouble.of(-Math.log(ar1Phi)) : OptionalDouble.empty();
  }
}
