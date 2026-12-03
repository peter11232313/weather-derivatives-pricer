package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.contract.HddPayoff;
import com.weatherderivatives.pricer.domain.contract.SettlementIndex;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitWindow;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationPaths;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuYearlyEffect;
import com.weatherderivatives.pricer.domain.pricing.SeasonOutcome;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Walk-forward backtest of the pricing methods (spec 008).
 *
 * <p>For each target season {@code y}, every method sees only the seasons {@code firstSeasonYear..y
 * − 1}, exactly as {@code POST /price} with {@code lastSeasonYear = y − 1} and {@code
 * targetSeasonYear = y} would (the OU fit window is {@code firstSeasonYear-01-01..(y − 1)-12-31},
 * spec 006 amendment D). The forecast is then scored against the realised season {@code y}. Every
 * day a method reads for target {@code y} is before the first accrual day of season {@code y}.
 *
 * <ul>
 *   <li>{@link Method#BURN}, {@link Method#DETRENDED_BURN}: the training indices (shifted for the
 *       detrended one) are the forecast ensemble; q05/q95 are their type 7 quantiles, the CRPS is
 *       the ensemble CRPS.
 *   <li>{@link Method#NORMAL}, {@link Method#DETRENDED_NORMAL}: N(μ, σ²) of the training indices;
 *       q05/q95 = μ ∓ 1.6449σ, closed-form CRPS.
 *   <li>{@link Method#OU}: the simulated path indices are the ensemble; target {@code y} uses seed
 *       {@code seed + y}.
 * </ul>
 */
public final class WalkForwardBacktest {

  /** Fewest training seasons before the first target, so every method (detrended: 10) runs. */
  public static final int MIN_TRAINING_SEASONS = 10;

  /** The 95% standard normal quantile, as spec 008 writes it. */
  private static final double Z95 = 1.6449;

  private WalkForwardBacktest() {}

  /**
   * Runs the backtest over the targets {@code firstTargetSeasonYear..lastTargetSeasonYear}.
   *
   * @param contract the contract terms; its months' years are only a template
   * @param temps daily temperatures covering every training and target season
   * @param firstSeasonYear first training season of every target (expanding window)
   * @param firstTargetSeasonYear first target season; at least {@value #MIN_TRAINING_SEASONS} after
   *     {@code firstSeasonYear}
   * @param lastTargetSeasonYear last target season
   * @param ou OU settings, or null to run only the four season-based methods
   * @return every target's forecasts and scores, and a summary per method
   * @throws NullPointerException if {@code contract} or {@code temps} is null (names it)
   * @throws IllegalArgumentException if {@code firstTargetSeasonYear > lastTargetSeasonYear}, there
   *     are fewer than {@value #MIN_TRAINING_SEASONS} training seasons, or a season is outside
   *     {@link LocalDate}'s range (names the argument and values)
   * @throws TemperatureDataException if a training or target season has a missing day (names the
   *     season and the date), or the OU fit fails for any reason, including a fitted model outside
   *     its valid range (names the target and the fit window; the fit's {@link
   *     IllegalArgumentException} is the cause), as {@code POST /price} reports it
   */
  public static BacktestResult run(
      HddContract contract,
      DailyTemps temps,
      int firstSeasonYear,
      int firstTargetSeasonYear,
      int lastTargetSeasonYear,
      OuSettings ou) {
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(temps, "temps");
    checkArguments(contract, firstSeasonYear, firstTargetSeasonYear, lastTargetSeasonYear);

    List<TargetOutcome> targets = new ArrayList<>();
    for (int y = firstTargetSeasonYear; y <= lastTargetSeasonYear; y++) {
      targets.add(target(contract, temps, firstSeasonYear, y, ou));
    }
    Map<Method, MethodSummary> summaries = new EnumMap<>(Method.class);
    for (Method m : Method.values()) {
      if (m != Method.OU || ou != null) {
        summaries.put(m, summarise(targets, m));
      }
    }
    return new BacktestResult(
        contract,
        firstSeasonYear,
        firstTargetSeasonYear,
        lastTargetSeasonYear,
        Optional.ofNullable(ou),
        targets,
        summaries);
  }

  /**
   * Checks the arguments of {@link #run} that need no data, so a caller can reject a request before
   * loading any (spec 006 amendment E). {@link #run} calls it; the messages are {@code run}'s.
   *
   * @param contract the contract terms
   * @param firstSeasonYear first training season of every target
   * @param firstTargetSeasonYear first target season; at least {@value #MIN_TRAINING_SEASONS} after
   *     {@code firstSeasonYear}
   * @param lastTargetSeasonYear last target season
   * @throws NullPointerException if {@code contract} is null
   * @throws IllegalArgumentException if {@code firstTargetSeasonYear > lastTargetSeasonYear}, there
   *     are fewer than {@value #MIN_TRAINING_SEASONS} training seasons, or a season year is outside
   *     the supported date range (each names the argument and the values)
   */
  public static void checkArguments(
      HddContract contract,
      int firstSeasonYear,
      int firstTargetSeasonYear,
      int lastTargetSeasonYear) {
    Objects.requireNonNull(contract, "contract");
    if (firstTargetSeasonYear > lastTargetSeasonYear) {
      throw new IllegalArgumentException(
          "firstTargetSeasonYear "
              + firstTargetSeasonYear
              + " is after lastTargetSeasonYear "
              + lastTargetSeasonYear);
    }
    long trainingSeasons = (long) firstTargetSeasonYear - firstSeasonYear;
    if (trainingSeasons < MIN_TRAINING_SEASONS) {
      throw new IllegalArgumentException(
          "firstTargetSeasonYear "
              + firstTargetSeasonYear
              + " needs at least "
              + MIN_TRAINING_SEASONS
              + " training seasons from firstSeasonYear "
              + firstSeasonYear
              + " but has "
              + trainingSeasons);
    }
    requireInRange(contract, firstSeasonYear, "firstSeasonYear");
    requireInRange(contract, lastTargetSeasonYear, "lastTargetSeasonYear");
  }

  private static void requireInRange(HddContract contract, int seasonYear, String name) {
    try {
      HddContract season = contract.forSeason(seasonYear);
      LocalDate.of(seasonYear, 1, 1);
      season.accrualStart().minusDays(1);
    } catch (DateTimeException e) {
      throw new IllegalArgumentException(
          name + " " + seasonYear + " is outside the supported date range", e);
    }
  }

  private static TargetOutcome target(
      HddContract contract, DailyTemps temps, int first, int y, OuSettings ou) {
    IndexDistributionResult plain = IndexDistributionAnalysis.run(contract, temps, first, y - 1);
    IndexDistributionResult detrended =
        IndexDistributionAnalysis.runDetrended(contract, temps, first, y - 1, y);

    HddContract season = contract.forSeason(y);
    double realisedIndex;
    try {
      realisedIndex = SettlementIndex.indexHddDegC(season, temps);
    } catch (TemperatureDataException e) {
      throw new TemperatureDataException(
          "season "
              + y
              + " ("
              + season.accrualStart()
              + ".."
              + season.accrualEndInclusive()
              + "): "
              + e.getMessage(),
          e);
    }
    double realisedPayoff = HddPayoff.payoffGbp(season, realisedIndex);

    Map<Method, Forecast> forecasts = new EnumMap<>(Method.class);
    forecasts.put(Method.BURN, seasonBased(plain, realisedIndex));
    forecasts.put(Method.NORMAL, normal(plain, realisedIndex));
    forecasts.put(Method.DETRENDED_BURN, seasonBased(detrended, realisedIndex));
    forecasts.put(Method.DETRENDED_NORMAL, normal(detrended, realisedIndex));
    if (ou != null) {
      forecasts.put(Method.OU, ou(contract, temps, first, y, ou, realisedIndex));
    }
    return new TargetOutcome(y, realisedIndex, realisedPayoff, forecasts);
  }

  private static Forecast seasonBased(IndexDistributionResult r, double realised) {
    double[] sorted =
        r.burn().seasons().stream().mapToDouble(SeasonOutcome::indexHddDegC).sorted().toArray();
    double q05 = OuSimulation.quantileType7(sorted, 0.05);
    double q95 = OuSimulation.quantileType7(sorted, 0.95);
    return new Forecast(
        r.burn().burnPriceGbp(),
        r.meanIndexHddDegC(),
        r.sdIndexHddDegC(),
        q05,
        q95,
        Crps.ensemble(sorted, realised),
        q05 <= realised && realised <= q95);
  }

  private static Forecast normal(IndexDistributionResult r, double realised) {
    double mu = r.meanIndexHddDegC();
    double sigma = r.sdIndexHddDegC();
    double q05 = mu - Z95 * sigma;
    double q95 = mu + Z95 * sigma;
    return new Forecast(
        r.expectedPayoffGbp(),
        mu,
        sigma,
        q05,
        q95,
        Crps.normal(mu, sigma, realised),
        q05 <= realised && realised <= q95);
  }

  private static Forecast ou(
      HddContract contract, DailyTemps temps, int first, int y, OuSettings ou, double realised) {
    // y - 1 >= first + MIN_TRAINING_SEASONS - 1 and y > y - 1, so the window is non-empty and
    // untrimmed: first-01-01..(y-1)-12-31.
    OuFitWindow window = OuFitWindow.of(contract, first, y - 1, y);
    LocalDate fitFirstDay = window.firstDay();
    LocalDate fitLastDay = window.lastDay();
    OuModel model;
    try {
      model = OuModelFit.fit(temps, fitFirstDay, fitLastDay);
    } catch (IllegalArgumentException e) {
      throw new TemperatureDataException(
          "target season "
              + y
              + ": OU fit window "
              + fitFirstDay
              + ".."
              + fitLastDay
              + ": "
              + e.getMessage(),
          e);
    }
    // The yearly random effect on this target's training window only (spec 007 amendment A).
    OuYearlyEffect effect = OuYearlyEffect.estimate(model, temps, window, contract);
    OuSimulationPaths paths =
        OuSimulation.simulate(model, contract, y, ou.paths(), ou.seed() + y, effect);
    OuSimulationResult r = paths.result();
    double q05 = r.indexQ05HddDegC();
    double q95 = r.indexQ95HddDegC();
    return new Forecast(
        r.expectedPayoffGbp(),
        r.meanIndexHddDegC(),
        r.sdIndexHddDegC(),
        q05,
        q95,
        Crps.ensemble(paths.sortedIndexHddDegC(), realised),
        q05 <= realised && realised <= q95);
  }

  /**
   * Summarises one method over the targets.
   *
   * @throws IllegalArgumentException if a target lacks a forecast of {@code method} or of {@link
   *     Method#DETRENDED_NORMAL}
   */
  static MethodSummary summarise(List<TargetOutcome> targets, Method method) {
    int n = targets.size();
    double[] payoffErrors = new double[n];
    double[] indexErrors = new double[n];
    double[] crps = new double[n];
    double[] crpsDiffs = new double[n];
    int inside = 0;
    for (int i = 0; i < n; i++) {
      TargetOutcome t = targets.get(i);
      Forecast f = t.required(method);
      payoffErrors[i] = t.payoffErrorGbp(method);
      indexErrors[i] = t.indexErrorHddDegC(method);
      crps[i] = f.crpsHddDegC();
      crpsDiffs[i] = f.crpsHddDegC() - t.required(Method.DETRENDED_NORMAL).crpsHddDegC();
      if (f.inside90()) {
        inside++;
      }
    }
    double sumSquares = 0.0;
    for (double e : payoffErrors) {
      sumSquares += e * e;
    }
    return new MethodSummary(
        n,
        mean(payoffErrors),
        stdError(payoffErrors),
        Math.sqrt(sumSquares / n),
        mean(indexErrors),
        stdError(indexErrors),
        inside,
        mean(crps),
        mean(crpsDiffs),
        stdError(crpsDiffs));
  }

  private static double mean(double[] values) {
    double sum = 0.0;
    for (double v : values) {
      sum += v;
    }
    return sum / values.length;
  }

  /** sd (n − 1, two-pass) / √n; exactly 0 when all values are equal; empty for one value. */
  private static OptionalDouble stdError(double[] values) {
    int n = values.length;
    if (n < 2) {
      return OptionalDouble.empty();
    }
    double mean = mean(values);
    double ss = 0.0;
    boolean allEqual = true;
    for (double v : values) {
      double d = v - mean;
      ss += d * d;
      allEqual &= v == values[0];
    }
    if (allEqual) {
      return OptionalDouble.of(0.0);
    }
    return OptionalDouble.of(Math.sqrt(ss / (n - 1)) / Math.sqrt(n));
  }
}
