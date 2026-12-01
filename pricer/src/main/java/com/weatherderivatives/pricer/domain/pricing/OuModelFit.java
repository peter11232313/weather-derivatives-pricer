package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Fits the seasonal Ornstein–Uhlenbeck model of spec 007 to a daily history.
 *
 * <ol>
 *   <li>Daily mean {@code T = (Tmax + Tmin) / 2} on every settlement day of the window that has
 *       data; a missing day is skipped, not an error.
 *   <li>Seasonal mean {@code S(t)} ({@link SeasonalMean}) by ordinary least squares (Householder
 *       QR) on all those days.
 *   <li>{@code X_t = T_t − S(t)}; φ by OLS without intercept, {@code Σ X_t X_{t−1} / Σ X_{t−1}²},
 *       over pairs of consecutive days only: a gap breaks the pair, it does not join the days
 *       around it.
 *   <li>Residuals {@code r_t = X_t − φ X_{t−1}} at each pair's later day; σ_m is their sample
 *       standard deviation (n − 1, two-pass) over the residuals whose day is in month m.
 * </ol>
 *
 * <p>An exactly seasonal history (RMS of X at most {@value #EXACT_FIT_RELATIVE_RMS} of the RMS of
 * T, i.e. rounding noise) has no persistence or volatility to estimate: the fit reports φ = 0,
 * every σ = 0 and no residual autocorrelation, instead of a ratio of rounding errors.
 */
public final class OuModelFit {

  /** Fewest days with data in the fit window (three years). */
  public static final int MIN_DAYS = 3 * 365;

  /** Fewest AR(1) residuals needed in every calendar month to estimate its σ. */
  public static final int MIN_RESIDUALS_PER_MONTH = 20;

  /** Relative RMS of the deseasonalised series at or below which it is treated as exactly 0. */
  static final double EXACT_FIT_RELATIVE_RMS = 1e-12;

  private OuModelFit() {}

  /**
   * Fits the model on the settlement days {@code firstDay..lastDay}; data outside the window is
   * ignored.
   *
   * @param temps daily temperatures; may have gaps
   * @param firstDay first day of the fit window (where the trend's year count is 0)
   * @param lastDay last day of the fit window, included
   * @return the fitted model
   * @throws NullPointerException if an argument is null (names it)
   * @throws IllegalArgumentException if {@code firstDay} is after {@code lastDay} (names both), the
   *     window has fewer than {@value #MIN_DAYS} days with data (names the count), a calendar month
   *     has fewer than {@value #MIN_RESIDUALS_PER_MONTH} residuals (names the month and count), or
   *     the fitted φ is not in (−1, 1)
   */
  public static OuModel fit(DailyTemps temps, LocalDate firstDay, LocalDate lastDay) {
    Objects.requireNonNull(temps, "temps");
    Objects.requireNonNull(firstDay, "firstDay");
    Objects.requireNonNull(lastDay, "lastDay");
    if (firstDay.isAfter(lastDay)) {
      throw new IllegalArgumentException("firstDay " + firstDay + " is after lastDay " + lastDay);
    }

    List<LocalDate> dates = new ArrayList<>();
    List<Double> tempsC = new ArrayList<>();
    for (LocalDate date = firstDay; !date.isAfter(lastDay); date = date.plusDays(1)) {
      Optional<DailyTemp> day = temps.find(date);
      if (day.isPresent()) {
        dates.add(date);
        tempsC.add(day.get().meanTempC());
      }
    }
    int n = dates.size();
    if (n < MIN_DAYS) {
      throw new IllegalArgumentException(
          "fit window "
              + firstDay
              + ".."
              + lastDay
              + " has "
              + n
              + " days with data; at least "
              + MIN_DAYS
              + " needed");
    }

    // Seasonal mean by OLS.
    double[][] design = new double[n][SeasonalMean.REGRESSOR_COUNT];
    double[] t = new double[n];
    for (int i = 0; i < n; i++) {
      SeasonalMean.regressors(firstDay, dates.get(i), design[i]);
      t[i] = tempsC.get(i);
    }
    double[] beta = LeastSquares.solve(design, t);
    SeasonalMean seasonal =
        new SeasonalMean(firstDay, beta[0], beta[1], beta[2], beta[3], beta[4], beta[5]);

    double[] x = new double[n];
    double xSq = 0.0;
    double tSq = 0.0;
    for (int i = 0; i < n; i++) {
      x[i] = t[i] - seasonal.meanTempC(dates.get(i));
      xSq += x[i] * x[i];
      tSq += t[i] * t[i];
    }
    boolean exactFit = Math.sqrt(xSq / n) <= EXACT_FIT_RELATIVE_RMS * Math.sqrt(tSq / n);

    // Consecutive-day pairs (i − 1, i): hasPredecessor[i] says whether day i has one.
    boolean[] hasPredecessor = new boolean[n];
    int pairCount = 0;
    int[] residualsPerMonth = new int[12];
    for (int i = 1; i < n; i++) {
      if (dates.get(i - 1).plusDays(1).equals(dates.get(i))) {
        hasPredecessor[i] = true;
        pairCount++;
        residualsPerMonth[dates.get(i).getMonthValue() - 1]++;
      }
    }
    for (Month month : Month.values()) {
      int count = residualsPerMonth[month.ordinal()];
      if (count < MIN_RESIDUALS_PER_MONTH) {
        throw new IllegalArgumentException(
            "month "
                + month
                + " has "
                + count
                + " AR(1) residuals in the fit window; at least "
                + MIN_RESIDUALS_PER_MONTH
                + " needed");
      }
    }

    if (exactFit) {
      return new OuModel(
          seasonal,
          lastDay,
          0.0,
          Collections.nCopies(12, 0.0),
          new OuFitDiagnostics(n, pairCount, OptionalDouble.empty()));
    }

    double sxy = 0.0;
    double sxx = 0.0;
    for (int i = 1; i < n; i++) {
      if (hasPredecessor[i]) {
        sxy += x[i] * x[i - 1];
        sxx += x[i - 1] * x[i - 1];
      }
    }
    double phi = sxy / sxx;

    double[] residual = new double[n];
    double[] monthSum = new double[12];
    double residualSum = 0.0;
    for (int i = 1; i < n; i++) {
      if (hasPredecessor[i]) {
        residual[i] = x[i] - phi * x[i - 1];
        monthSum[dates.get(i).getMonthValue() - 1] += residual[i];
        residualSum += residual[i];
      }
    }
    double[] monthSs = new double[12];
    for (int i = 1; i < n; i++) {
      if (hasPredecessor[i]) {
        int m = dates.get(i).getMonthValue() - 1;
        double d = residual[i] - monthSum[m] / residualsPerMonth[m];
        monthSs[m] += d * d;
      }
    }
    List<Double> sigmas = new ArrayList<>(12);
    for (int m = 0; m < 12; m++) {
      sigmas.add(Math.sqrt(monthSs[m] / (residualsPerMonth[m] - 1)));
    }

    return new OuModel(
        seasonal,
        lastDay,
        phi,
        sigmas,
        new OuFitDiagnostics(
            n, pairCount, lag1Autocorrelation(residual, hasPredecessor, residualSum / pairCount)));
  }

  /**
   * Lag-1 autocorrelation of the residuals: {@code Σ (r_t − r̄)(r_{t−1} − r̄)} over consecutive
   * residuals, divided by {@code Σ (r_t − r̄)²} over all residuals.
   */
  private static OptionalDouble lag1Autocorrelation(
      double[] residual, boolean[] hasResidual, double meanResidual) {
    double num = 0.0;
    double den = 0.0;
    int lagPairs = 0;
    for (int i = 1; i < residual.length; i++) {
      if (!hasResidual[i]) {
        continue;
      }
      double d = residual[i] - meanResidual;
      den += d * d;
      if (hasResidual[i - 1]) {
        num += d * (residual[i - 1] - meanResidual);
        lagPairs++;
      }
    }
    if (lagPairs == 0 || !(den > 0)) {
      return OptionalDouble.empty();
    }
    return OptionalDouble.of(num / den);
  }
}
