package com.weatherderivatives.pricer.domain.pricing;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Seasonal mean daily temperature of the OU model (spec 007): {@code S(t) = a + b·y + Σ_{k=1,2}
 * [c_k cos(2πkτ) + s_k sin(2πkτ)]}, with {@code y} = days since {@code firstDay} / 365.25 and
 * {@code τ} = day of year / 365.25 (so 29 February and day 366 fit in). A date after the fit window
 * just has a larger {@code y}: that is how the trend is extrapolated to a target season.
 *
 * <p>Uses {@link StrictMath} for the harmonics, so a value does not depend on the JVM vendor.
 *
 * @param firstDay first day of the fit window, where {@code y = 0}
 * @param interceptC {@code a}, °C
 * @param trendDegCPerYear {@code b}, °C per year
 * @param cos1C {@code c_1}, °C
 * @param sin1C {@code s_1}, °C
 * @param cos2C {@code c_2}, °C
 * @param sin2C {@code s_2}, °C
 */
public record SeasonalMean(
    LocalDate firstDay,
    double interceptC,
    double trendDegCPerYear,
    double cos1C,
    double sin1C,
    double cos2C,
    double sin2C) {

  /** Number of regressors: intercept, trend and two harmonic pairs. */
  static final int REGRESSOR_COUNT = 6;

  private static final double DAYS_PER_YEAR = 365.25;

  /**
   * Validates the components.
   *
   * @throws NullPointerException if {@code firstDay} is null
   * @throws IllegalArgumentException if a coefficient is not finite (names it and its value)
   */
  public SeasonalMean {
    Objects.requireNonNull(firstDay, "firstDay");
    requireFinite(interceptC, "interceptC");
    requireFinite(trendDegCPerYear, "trendDegCPerYear");
    requireFinite(cos1C, "cos1C");
    requireFinite(sin1C, "sin1C");
    requireFinite(cos2C, "cos2C");
    requireFinite(sin2C, "sin2C");
  }

  /**
   * Returns the seasonal mean temperature on a day.
   *
   * @param date settlement day (ADR 0005); may be before or after the fit window
   * @return {@code S(date)} in °C
   * @throws NullPointerException if {@code date} is null
   */
  public double meanTempC(LocalDate date) {
    double[] r = new double[REGRESSOR_COUNT];
    regressors(firstDay, date, r);
    return interceptC * r[0]
        + trendDegCPerYear * r[1]
        + cos1C * r[2]
        + sin1C * r[3]
        + cos2C * r[4]
        + sin2C * r[5];
  }

  /**
   * Fills {@code out} with the regressors {@code [1, y, cos 2πτ, sin 2πτ, cos 4πτ, sin 4πτ]} of
   * {@code date}; the fit and {@link #meanTempC} share this one formula.
   */
  static void regressors(LocalDate firstDay, LocalDate date, double[] out) {
    Objects.requireNonNull(date, "date");
    double years = ChronoUnit.DAYS.between(firstDay, date) / DAYS_PER_YEAR;
    double angle = 2 * Math.PI * (date.getDayOfYear() / DAYS_PER_YEAR);
    out[0] = 1.0;
    out[1] = years;
    out[2] = StrictMath.cos(angle);
    out[3] = StrictMath.sin(angle);
    out[4] = StrictMath.cos(2 * angle);
    out[5] = StrictMath.sin(2 * angle);
  }

  private static void requireFinite(double value, String name) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(name + " must be finite but was " + value);
    }
  }
}
