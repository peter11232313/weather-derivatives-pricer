package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Yearly random effect of the OU model (spec 007 amendment A): in a simulated season the
 * temperature is T = S(t) + U + X_t, with one U ~ N(0, σ_U²) per path. A daily AR(1) forgets in
 * days, so on its own it has no year-to-year persistence and understates the spread of long-season
 * indices.
 *
 * <p>σ_U is estimated per contract by the method of moments on the model's fit window. For each
 * historical season whose accrual days all lie in the window and all have data, X̄_s is the mean of
 * T − S over its accrual days. The observed variance of the X̄_s is compared with the variance the
 * fitted AR(1) alone gives to such a mean (exact, not simulated), and σ_U² is the excess: {@code
 * max(0, observed − AR-implied)}. Rules, in order (amendment A decisions):
 *
 * <ol>
 *   <li>fewer than {@value #MIN_SEASONS} usable seasons: σ_U = 0;
 *   <li>an observed spread at rounding level (√observed at most {@code
 *       OuModelFit.EXACT_FIT_RELATIVE_RMS} of the RMS of T over the used days): σ_U = 0, as the
 *       fit's exact-fit rule;
 *   <li>otherwise σ_U = √max(0, observed − AR-implied).
 * </ol>
 *
 * <p>The fitted φ and σ absorb part of a true yearly effect, so σ_U is biased low (amendment A,
 * decision 7); in-sample, AR-implied + σ_U² still matches the observed variance.
 *
 * @param sigmaUC standard deviation of the per-season shift U, °C
 * @param seasonCount historical seasons used for the estimate
 * @param observedVarianceC2 sample variance (n − 1) of the season-mean deseasonalised temperature,
 *     °C²; empty with fewer than 2 seasons
 * @param arImpliedVarianceC2 mean over the used seasons of the AR(1)-implied variance of that
 *     season mean, °C²; empty with no season
 */
public record OuYearlyEffect(
    double sigmaUC,
    int seasonCount,
    OptionalDouble observedVarianceC2,
    OptionalDouble arImpliedVarianceC2) {

  /** Fewest usable seasons for a non-zero estimate (amendment A decision 2). */
  public static final int MIN_SEASONS = 10;

  /** No yearly effect: spec 007's model. */
  public static final OuYearlyEffect NONE =
      new OuYearlyEffect(0.0, 0, OptionalDouble.empty(), OptionalDouble.empty());

  /**
   * Checks the components.
   *
   * @throws NullPointerException if an optional is null (names it)
   * @throws IllegalArgumentException if {@code sigmaUC} is negative or not finite, or {@code
   *     seasonCount} is negative (names the field and value)
   */
  public OuYearlyEffect {
    Objects.requireNonNull(observedVarianceC2, "observedVarianceC2");
    Objects.requireNonNull(arImpliedVarianceC2, "arImpliedVarianceC2");
    if (!Double.isFinite(sigmaUC) || sigmaUC < 0) {
      throw new IllegalArgumentException("sigmaUC must be finite and >= 0 but was " + sigmaUC);
    }
    if (seasonCount < 0) {
      throw new IllegalArgumentException("seasonCount must be >= 0 but was " + seasonCount);
    }
  }

  /**
   * Estimates the yearly effect for a contract on the model's fit window.
   *
   * @param model the fitted model
   * @param temps the data the model was fitted on
   * @param window the model's fit window ({@code model.seasonal().firstDay()..model.lastDay()})
   * @param contract the contract; its accrual months define a season
   * @return the estimate; {@link #sigmaUC()} is 0 under the rules in the class description
   * @throws NullPointerException if an argument is null
   * @throws IllegalArgumentException if {@code window} is not the model's fit window (names both)
   */
  public static OuYearlyEffect estimate(
      OuModel model, DailyTemps temps, OuFitWindow window, HddContract contract) {
    Objects.requireNonNull(model, "model");
    Objects.requireNonNull(temps, "temps");
    Objects.requireNonNull(window, "window");
    Objects.requireNonNull(contract, "contract");
    LocalDate fitFirst = model.seasonal().firstDay();
    LocalDate fitLast = model.lastDay();
    if (!window.firstDay().equals(fitFirst) || !window.lastDay().equals(fitLast)) {
      throw new IllegalArgumentException(
          "window "
              + window.firstDay()
              + ".."
              + window.lastDay()
              + " is not the model's fit window "
              + fitFirst
              + ".."
              + fitLast);
    }

    int n = 0;
    double sumMean = 0.0;
    double sumMeanSq = 0.0;
    double sumArVar = 0.0;
    double sumTempSq = 0.0;
    long tempDays = 0;
    double[] seasonMeans = new double[fitLast.getYear() - fitFirst.getYear() + 1];
    for (int y = fitFirst.getYear(); y <= fitLast.getYear(); y++) {
      HddContract season;
      try {
        season = contract.forSeason(y);
      } catch (DateTimeException e) {
        continue;
      }
      LocalDate start = season.accrualStart();
      LocalDate end = season.accrualEndInclusive();
      if (start.isBefore(fitFirst) || end.isAfter(fitLast)) {
        continue;
      }
      int days = Math.toIntExact(ChronoUnit.DAYS.between(start, end) + 1);
      double sumX = 0.0;
      double sumTSq = 0.0;
      boolean complete = true;
      for (int i = 0; i < days; i++) {
        LocalDate d = start.plusDays(i);
        Optional<DailyTemp> day = temps.find(d);
        if (day.isEmpty()) {
          complete = false;
          break;
        }
        double t = day.get().meanTempC();
        sumX += t - model.seasonal().meanTempC(d);
        sumTSq += t * t;
      }
      if (!complete) {
        continue;
      }
      double mean = sumX / days;
      seasonMeans[n] = mean;
      n++;
      sumMean += mean;
      sumTempSq += sumTSq;
      tempDays += days;
      sumArVar += arImpliedVarianceC2(model, start, end);
    }
    if (n == 0) {
      return NONE;
    }
    OptionalDouble arImplied = OptionalDouble.of(sumArVar / n);
    if (n < 2) {
      return new OuYearlyEffect(0.0, n, OptionalDouble.empty(), arImplied);
    }
    // Two-pass sample variance (n − 1).
    double avg = sumMean / n;
    for (int i = 0; i < n; i++) {
      double dev = seasonMeans[i] - avg;
      sumMeanSq += dev * dev;
    }
    double observed = sumMeanSq / (n - 1);
    OptionalDouble observedOpt = OptionalDouble.of(observed);
    if (n < MIN_SEASONS) {
      return new OuYearlyEffect(0.0, n, observedOpt, arImplied);
    }
    double rmsT = Math.sqrt(sumTempSq / tempDays);
    if (Math.sqrt(observed) <= OuModelFit.EXACT_FIT_RELATIVE_RMS * rmsT) {
      return new OuYearlyEffect(0.0, n, observedOpt, arImplied);
    }
    double excess = observed - arImplied.getAsDouble();
    return new OuYearlyEffect(excess > 0 ? Math.sqrt(excess) : 0.0, n, observedOpt, arImplied);
  }

  /**
   * Variance of the mean of the fitted AR(1) over the days {@code first..last}, with the start
   * drawn from the stationary distribution of the month of the day before {@code first}, as {@link
   * OuSimulation} starts: V_0 = σ_{m(first−1)}² / (1 − φ²), V_t = φ²·V_{t−1} + σ_{m(t)}², Cov(X_i,
   * X_j) = φ^{|j−i|}·V_{min(i,j)}, Var(X̄) = (1/n²) Σ_i Σ_j Cov(X_i, X_j). Computed in O(n) as
   * (1/n²) Σ_i V_i·(2G_i − 1) with G_n = 1, G_i = 1 + φ·G_{i+1}.
   */
  static double arImpliedVarianceC2(OuModel model, LocalDate first, LocalDate last) {
    double phi = model.ar1Phi();
    int n = Math.toIntExact(ChronoUnit.DAYS.between(first, last) + 1);
    double[] v = new double[n];
    double sigmaStart = model.sigmaC(first.minusDays(1).getMonth());
    double prev = sigmaStart * sigmaStart / (1 - phi * phi);
    for (int i = 0; i < n; i++) {
      double s = model.sigmaC(first.plusDays(i).getMonth());
      prev = phi * phi * prev + s * s;
      v[i] = prev;
    }
    double g = 0.0;
    double sum = 0.0;
    for (int i = n - 1; i >= 0; i--) {
      g = 1 + phi * g;
      sum += v[i] * (2 * g - 1);
    }
    return sum / ((double) n * n);
  }
}
