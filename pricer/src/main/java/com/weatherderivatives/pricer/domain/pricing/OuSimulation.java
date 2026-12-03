package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.contract.HddPayoff;
import com.weatherderivatives.pricer.domain.contract.SettlementIndex;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Prices an HDD contract by Monte Carlo under a fitted daily OU model (spec 007).
 *
 * <p>Each path simulates the target season's accrual days:
 *
 * <ul>
 *   <li>start {@code X_0} (the day before accrual) from the stationary distribution {@code N(0,
 *       σ_0² / (1 − φ²))}, {@code σ_0} = σ of that day's month: exact for a constant σ, the usual
 *       approximation with monthly σ, since the process forgets its start within days;
 *   <li>{@code X_i = φ·X_{i−1} + σ_m(i)·z_i} and {@code T_i = S(date_i) + X_i}, with the seasonal
 *       mean's trend extrapolated to the date;
 *   <li>each day becomes {@code DailyTemp(date, T, T)}, so {@link SettlementIndex} and {@link
 *       HddPayoff} give the index and payoff with the contract's rounding and cap unchanged. This
 *       is valid because the HDD index uses only the daily mean; an index on Tmax or Tmin alone
 *       would need both simulated.
 * </ul>
 *
 * <p><b>Reproducible:</b> one {@code L64X128MixRandom} generator, created from the caller's seed,
 * draws standard normals ({@link RandomGenerator#nextGaussian()}) in a fixed order: path 0 to paths
 * − 1, and within a path {@code z_0} then {@code z_1..z_N} in date order. Same inputs and seed give
 * a bit-identical result on the same JVM.
 */
public final class OuSimulation {

  /** Largest allowed number of paths. */
  public static final int MAX_PATHS = 1_000_000;

  /** The JDK generator algorithm (in {@code jdk.random}); a specified algorithm, not vendor's. */
  static final String GENERATOR = "L64X128MixRandom";

  private OuSimulation() {}

  /**
   * Prices {@code contract} shifted to {@code targetSeasonYear}.
   *
   * @param model the fitted model
   * @param contract the contract terms; shifted with {@link HddContract#forSeason(int)}
   * @param targetSeasonYear year of the target season's first accrual day
   * @param paths number of paths, 1..{@value #MAX_PATHS}
   * @param seed generator seed
   * @return payoff and index statistics over the paths
   * @throws NullPointerException if {@code model} or {@code contract} is null (names it)
   * @throws IllegalArgumentException if {@code paths} is outside 1..{@value #MAX_PATHS}, or the
   *     target season (or the day before it) is outside {@link LocalDate}'s range; each names the
   *     argument and value
   */
  public static OuSimulationResult price(
      OuModel model, HddContract contract, int targetSeasonYear, int paths, long seed) {
    return simulate(model, contract, targetSeasonYear, paths, seed).result();
  }

  /**
   * Prices with a yearly random effect (spec 007 amendment A): each path draws one shift U ~ N(0,
   * σ_U²) and adds it to every accrual day; σ_U = 0 gives exactly {@link #price}.
   *
   * @param model the fitted model
   * @param contract the contract
   * @param targetSeasonYear the season to price
   * @param paths number of paths
   * @param seed random seed
   * @param yearlyEffect the yearly effect; {@link OuYearlyEffect#NONE} for spec 007's model
   * @return the result
   * @throws NullPointerException if an argument is null
   * @throws IllegalArgumentException as {@link #price(OuModel, HddContract, int, int, long)}
   */
  public static OuSimulationResult price(
      OuModel model,
      HddContract contract,
      int targetSeasonYear,
      int paths,
      long seed,
      OuYearlyEffect yearlyEffect) {
    return simulate(model, contract, targetSeasonYear, paths, seed, yearlyEffect).result();
  }

  /**
   * Simulates with a yearly random effect (spec 007 amendment A). U is drawn once per path, at the
   * start of the path, from a second {@code L64X128MixRandom} created with {@code ~seed}, so the X
   * paths are unchanged; with σ_U = 0 no second generator is made and the result equals {@link
   * #simulate(OuModel, HddContract, int, int, long)} bit for bit.
   *
   * @param model the fitted model
   * @param contract the contract
   * @param targetSeasonYear the season to price
   * @param paths number of paths
   * @param seed random seed
   * @param yearlyEffect the yearly effect; {@link OuYearlyEffect#NONE} for spec 007's model
   * @return the result and the sorted path indices
   * @throws NullPointerException if an argument is null
   * @throws IllegalArgumentException as {@link #price(OuModel, HddContract, int, int, long)}
   */
  public static OuSimulationPaths simulate(
      OuModel model,
      HddContract contract,
      int targetSeasonYear,
      int paths,
      long seed,
      OuYearlyEffect yearlyEffect) {
    Objects.requireNonNull(yearlyEffect, "yearlyEffect");
    return simulateCore(model, contract, targetSeasonYear, paths, seed, yearlyEffect);
  }

  /**
   * Prices {@code contract} shifted to {@code targetSeasonYear}, as {@link #price}, and also keeps
   * every path's settlement index (spec 008: the backtest scores the whole simulated distribution).
   * {@code simulate(..).result()} equals {@code price(..)} with the same arguments, bit for bit.
   *
   * @param model the fitted model
   * @param contract the contract terms; shifted with {@link HddContract#forSeason(int)}
   * @param targetSeasonYear year of the target season's first accrual day
   * @param paths number of paths, 1..{@value #MAX_PATHS}
   * @param seed generator seed
   * @return the summary result and the sorted path indices
   * @throws NullPointerException if {@code model} or {@code contract} is null (names it)
   * @throws IllegalArgumentException if {@code paths} is outside 1..{@value #MAX_PATHS}, or the
   *     target season (or the day before it) is outside {@link LocalDate}'s range; each names the
   *     argument and value
   */
  public static OuSimulationPaths simulate(
      OuModel model, HddContract contract, int targetSeasonYear, int paths, long seed) {
    return simulate(model, contract, targetSeasonYear, paths, seed, OuYearlyEffect.NONE);
  }

  private static OuSimulationPaths simulateCore(
      OuModel model,
      HddContract contract,
      int targetSeasonYear,
      int paths,
      long seed,
      OuYearlyEffect yearlyEffect) {
    Objects.requireNonNull(model, "model");
    Objects.requireNonNull(contract, "contract");
    if (paths < 1 || paths > MAX_PATHS) {
      throw new IllegalArgumentException("paths must be in 1.." + MAX_PATHS + " but was " + paths);
    }
    HddContract season;
    LocalDate start;
    LocalDate dayBefore;
    try {
      season = contract.forSeason(targetSeasonYear);
      start = season.accrualStart();
      dayBefore = start.minusDays(1);
    } catch (DateTimeException e) {
      throw new IllegalArgumentException(
          "targetSeasonYear "
              + targetSeasonYear
              + " puts the accrual period outside the supported date range",
          e);
    }

    int days = Math.toIntExact(ChronoUnit.DAYS.between(start, season.accrualEndInclusive()) + 1);
    LocalDate[] dates = new LocalDate[days];
    double[] seasonalC = new double[days];
    double[] sigmaC = new double[days];
    for (int i = 0; i < days; i++) {
      dates[i] = start.plusDays(i);
      seasonalC[i] = model.seasonal().meanTempC(dates[i]);
      sigmaC[i] = model.sigmaC(dates[i].getMonth());
    }
    double phi = model.ar1Phi();
    double startSdC = model.sigmaC(dayBefore.getMonth()) / Math.sqrt(1 - phi * phi);

    RandomGenerator rng = RandomGeneratorFactory.of(GENERATOR).create(seed);
    double sigmaUC = yearlyEffect.sigmaUC();
    boolean withU = sigmaUC > 0;
    // A separate stream for U (amendment A), so the X paths are those of spec 007's model.
    RandomGenerator rngU = withU ? RandomGeneratorFactory.of(GENERATOR).create(~seed) : null;
    double[] index = new double[paths];
    double[] payoff = new double[paths];
    List<DailyTemp> path = new ArrayList<>(days);
    for (int p = 0; p < paths; p++) {
      path.clear();
      double u = withU ? sigmaUC * rngU.nextGaussian() : 0.0;
      double x = startSdC * rng.nextGaussian();
      for (int i = 0; i < days; i++) {
        x = phi * x + sigmaC[i] * rng.nextGaussian();
        double tempC = withU ? seasonalC[i] + u + x : seasonalC[i] + x;
        path.add(new DailyTemp(dates[i], tempC, tempC));
      }
      index[p] = SettlementIndex.indexHddDegC(season, path);
      payoff[p] = HddPayoff.payoffGbp(season, index[p]);
    }

    double payoffSd = sampleSd(payoff);
    double[] sortedIndex = index.clone();
    Arrays.sort(sortedIndex);
    double minPayoff = Double.POSITIVE_INFINITY;
    double maxPayoff = Double.NEGATIVE_INFINITY;
    for (double v : payoff) {
      minPayoff = Math.min(minPayoff, v);
      maxPayoff = Math.max(maxPayoff, v);
    }
    OuSimulationResult result =
        new OuSimulationResult(
            mean(payoff),
            payoffSd / Math.sqrt(paths),
            payoffSd,
            minPayoff,
            maxPayoff,
            mean(index),
            sampleSd(index),
            quantileType7(sortedIndex, 0.05),
            quantileType7(sortedIndex, 0.50),
            quantileType7(sortedIndex, 0.95),
            days,
            targetSeasonYear,
            paths,
            seed);
    return new OuSimulationPaths(result, sortedIndex);
  }

  /** Plain sum in path order over n; exactly the common value when all values are equal. */
  static double mean(double[] values) {
    if (allEqual(values)) {
      return values[0];
    }
    double sum = 0.0;
    for (double v : values) {
      sum += v;
    }
    return sum / values.length;
  }

  /** Two-pass sample standard deviation (n − 1); 0.0 for one value or all values equal. */
  static double sampleSd(double[] values) {
    if (values.length < 2 || allEqual(values)) {
      return 0.0;
    }
    double mean = mean(values);
    double ss = 0.0;
    for (double v : values) {
      double d = v - mean;
      ss += d * d;
    }
    return Math.sqrt(ss / (values.length - 1));
  }

  /**
   * Hyndman–Fan type 7 quantile of sorted values: {@code h = (n − 1)p}, {@code x[⌊h⌋] + (h −
   * ⌊h⌋)(x[⌊h⌋ + 1] − x[⌊h⌋])}.
   *
   * @param sorted values in ascending order, at least one
   * @param p probability in [0, 1]
   * @return the type 7 quantile; for {@code p = 1} the largest value
   */
  public static double quantileType7(double[] sorted, double p) {
    double h = (sorted.length - 1) * p;
    int lo = (int) Math.floor(h);
    if (lo + 1 >= sorted.length) {
      return sorted[sorted.length - 1];
    }
    return sorted[lo] + (h - lo) * (sorted[lo + 1] - sorted[lo]);
  }

  private static boolean allEqual(double[] values) {
    for (double v : values) {
      if (v != values[0]) {
        return false;
      }
    }
    return true;
  }
}
