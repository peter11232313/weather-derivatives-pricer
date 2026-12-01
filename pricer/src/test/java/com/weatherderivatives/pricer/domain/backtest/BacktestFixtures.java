package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Shared test data for spec 008: daily temperatures simulated from a known OU model with no trend,
 * and the contracts the backtest tests price. Adapted (copied) from {@code
 * OuModelFitTest.simulated}, with the trend coefficient set to 0.
 */
public final class BacktestFixtures {

  // Seasonal mean S(t) = A + C1 cos 2πτ + S1 sin 2πτ + C2 cos 4πτ + S2 sin 4πτ, no trend.
  private static final double A = 10.0;
  private static final double C1 = -7.0;
  private static final double S1 = -2.0;
  private static final double C2 = 0.5;
  private static final double S2 = 0.3;

  /** AR(1) coefficient of the simulated anomaly. */
  public static final double PHI = 0.8;

  /** Seed of the default simulated history (any fixed value; chosen once). */
  public static final long DATA_SEED = 8_008L;

  private BacktestFixtures() {}

  /** σ_m = 2.0 + 0.5·cos(2π(m − 1)/12) °C. */
  public static double trueSigmaC(Month month) {
    return 2.0 + 0.5 * Math.cos(2 * Math.PI * (month.getValue() - 1) / 12.0);
  }

  /** The true seasonal mean S(t) in °C; τ = day of year / 365.25. */
  public static double trueSeasonalC(LocalDate date) {
    double tau = date.getDayOfYear() / 365.25;
    return A
        + C1 * Math.cos(2 * Math.PI * tau)
        + S1 * Math.sin(2 * Math.PI * tau)
        + C2 * Math.cos(4 * Math.PI * tau)
        + S2 * Math.sin(4 * Math.PI * tau);
  }

  /**
   * Every day in {@code first..last}: T = S(t) + X_t, X_t = φ·X_{t−1} + σ_m(t)·ε_t, X on the first
   * day drawn from N(0, σ_m² / (1 − φ²)); Tmax/Tmin = T ± 2. One seeded {@code L64X128MixRandom}.
   */
  public static List<DailyTemp> simulatedDays(LocalDate first, LocalDate last, long seed) {
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
    List<DailyTemp> days = new ArrayList<>();
    double x = trueSigmaC(first.getMonth()) / Math.sqrt(1 - PHI * PHI) * rng.nextGaussian();
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      if (!d.equals(first)) {
        x = PHI * x + trueSigmaC(d.getMonth()) * rng.nextGaussian();
      }
      double t = trueSeasonalC(d) + x;
      days.add(new DailyTemp(d, t + 2.0, t - 2.0));
    }
    return days;
  }

  /** {@link #simulatedDays} from 1991-01-01 to 2006-03-31 with {@link #DATA_SEED}. */
  public static List<DailyTemp> defaultDays() {
    return simulatedDays(LocalDate.of(1991, 1, 1), LocalDate.of(2006, 3, 31), DATA_SEED);
  }

  /** {@link #defaultDays()} as a series. */
  public static DailyTemps defaultTemps() {
    return DailyTemps.of(defaultDays());
  }

  /** January call: K 400 °C·day, tick £20, no cap, no daily rounding, base 18 °C. */
  public static HddContract januaryCall() {
    YearMonth jan = YearMonth.of(2001, 1);
    return HddContract.of(
        ContractType.CALL, jan, jan, 400.0, 20.0, OptionalDouble.empty(), OptionalInt.empty());
  }

  /** Nov–Mar call: K 1800 °C·day, tick £20, no cap, no daily rounding, base 18 °C. */
  public static HddContract novMarCall() {
    return HddContract.of(
        ContractType.CALL,
        YearMonth.of(2001, 11),
        YearMonth.of(2002, 3),
        1800.0,
        20.0,
        OptionalDouble.empty(),
        OptionalInt.empty());
  }

  /** A copy of {@code days} with every day on or after {@code from} set to Tmax = Tmin = tempC. */
  public static List<DailyTemp> hotFrom(List<DailyTemp> days, LocalDate from, double tempC) {
    List<DailyTemp> out = new ArrayList<>(days.size());
    for (DailyTemp day : days) {
      out.add(day.date().isBefore(from) ? day : new DailyTemp(day.date(), tempC, tempC));
    }
    return out;
  }

  /** A copy of {@code days} without the entry for {@code date}. */
  public static List<DailyTemp> without(List<DailyTemp> days, LocalDate date) {
    List<DailyTemp> out = new ArrayList<>(days.size());
    for (DailyTemp day : days) {
      if (!day.date().equals(date)) {
        out.add(day);
      }
    }
    return out;
  }
}
