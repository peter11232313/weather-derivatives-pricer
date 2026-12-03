package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Test data for spec 007 amendment A: daily temperatures from a known OU model (London-like φ and
 * σ, {@link BacktestFixtures#trueSeasonalC} as the seasonal mean, no trend) plus a true yearly
 * effect {@code U_s ~ N(0, σ_U²)} added to every accrual day of season {@code s} of a contract.
 */
public final class YearlyEffectFixtures {

  /** AR(1) coefficient of the simulated anomaly, near London's fitted φ. */
  public static final double PHI = 0.78;

  /** Seed of the daily AR(1) noise (any fixed value; chosen once, before the first run). */
  public static final long X_SEED = 7_101L;

  /** Seed of the per-season shifts U_s (any fixed value; chosen once, before the first run). */
  public static final long U_SEED = 7_102L;

  private YearlyEffectFixtures() {}

  /** σ_m = 1.65 + 0.2·cos(2π(m − 1)/12) °C. */
  public static double trueSigmaC(Month month) {
    return 1.65 + 0.2 * Math.cos(2 * Math.PI * (month.getValue() - 1) / 12.0);
  }

  /**
   * The true model as an {@link OuModel}: no trend, φ = {@link #PHI}, σ_m = {@link #trueSigmaC}.
   */
  public static OuModel trueModel(LocalDate firstDay, LocalDate lastDay) {
    List<Double> sigmas = new ArrayList<>();
    for (Month m : Month.values()) {
      sigmas.add(trueSigmaC(m));
    }
    return new OuModel(
        // the seasonal component is not used by the AR-implied variance; any valid mean will do
        new SeasonalMean(firstDay, 10.0, 0, 0, 0, 0, 0),
        lastDay,
        PHI,
        sigmas,
        new OuFitDiagnostics(0, 0, OptionalDouble.empty()));
  }

  /**
   * Every day in {@code first..last}: {@code T = S(t) + U_s + X_t}, with {@code S} = {@link
   * BacktestFixtures#trueSeasonalC}, {@code X_t = φ·X_{t−1} + σ_m(t)·ε_t} (stationary start, one
   * {@code L64X128MixRandom} from {@code xSeed}) and {@code U_s = σ_U·z_s} on every accrual day of
   * {@code contract.forSeason(s)}, {@code z_s} drawn from a second generator ({@code uSeed}) for
   * {@code s} = {@code first.getYear()..last.getYear()} in order. Days outside every accrual period
   * get no shift. Tmax/Tmin = T ± 2.
   */
  public static List<DailyTemp> simulatedDays(
      LocalDate first,
      LocalDate last,
      HddContract contract,
      double sigmaUC,
      long xSeed,
      long uSeed) {
    RandomGenerator uRng = RandomGeneratorFactory.of("L64X128MixRandom").create(uSeed);
    Map<LocalDate, Double> shiftC = new HashMap<>();
    for (int s = first.getYear(); s <= last.getYear(); s++) {
      double u = sigmaUC * uRng.nextGaussian();
      HddContract season = contract.forSeason(s);
      for (LocalDate d = season.accrualStart();
          !d.isAfter(season.accrualEndInclusive());
          d = d.plusDays(1)) {
        shiftC.put(d, u);
      }
    }
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(xSeed);
    List<DailyTemp> days = new ArrayList<>();
    double x = trueSigmaC(first.getMonth()) / Math.sqrt(1 - PHI * PHI) * rng.nextGaussian();
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      if (!d.equals(first)) {
        x = PHI * x + trueSigmaC(d.getMonth()) * rng.nextGaussian();
      }
      double t = BacktestFixtures.trueSeasonalC(d) + shiftC.getOrDefault(d, 0.0) + x;
      days.add(new DailyTemp(d, t + 2.0, t - 2.0));
    }
    return days;
  }

  /** {@link #simulatedDays} with {@link #X_SEED} and {@link #U_SEED}. */
  public static List<DailyTemp> simulatedDays(
      LocalDate first, LocalDate last, HddContract contract, double sigmaUC) {
    return simulatedDays(first, last, contract, sigmaUC, X_SEED, U_SEED);
  }

  /**
   * Reference AR(1)-implied variance of the mean of X over {@code first..last}, written
   * independently of the main code: {@code V_0 = σ_{m(first−1)}² / (1 − φ²)}, {@code V_t =
   * φ²·V_{t−1} + σ_{m(t)}²}, {@code Var(X̄) = (1/n²) Σ_i Σ_j φ^{|j−i|} V_{min(i,j)}}.
   */
  public static double referenceArImpliedVarianceC2(
      OuModel model, LocalDate first, LocalDate last) {
    double phi = model.ar1Phi();
    List<Double> v = new ArrayList<>();
    double sigma0 = model.sigmaC(first.minusDays(1).getMonth());
    double prev = sigma0 * sigma0 / (1 - phi * phi);
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      double s = model.sigmaC(d.getMonth());
      prev = phi * phi * prev + s * s;
      v.add(prev);
    }
    int n = v.size();
    double sum = 0.0;
    for (int i = 0; i < n; i++) {
      sum += v.get(i);
      double phiK = 1.0;
      for (int j = i + 1; j < n; j++) {
        phiK *= phi;
        sum += 2 * phiK * v.get(i);
      }
    }
    return sum / ((double) n * n);
  }
}
