package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.contract.HddPayoff;
import com.weatherderivatives.pricer.domain.contract.SettlementIndex;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 007 acceptance criteria for {@link OuSimulation} (AC4 to AC9). */
class OuSimulationTest {

  private static final LocalDate FIRST_DAY = LocalDate.of(1991, 1, 1);
  private static final LocalDate LAST_DAY = LocalDate.of(2022, 12, 31);
  private static final OuFitDiagnostics DIAGNOSTICS =
      new OuFitDiagnostics(11_688, 11_687, OptionalDouble.empty());

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  private static SeasonalMean constantMean(double tempC) {
    return new SeasonalMean(FIRST_DAY, tempC, 0, 0, 0, 0, 0);
  }

  private static OuModel model(SeasonalMean seasonal, double phi, List<Double> sigmas) {
    return new OuModel(seasonal, LAST_DAY, phi, sigmas, DIAGNOSTICS);
  }

  private static OuModel model(SeasonalMean seasonal, double phi, double sigmaC) {
    return model(seasonal, phi, Collections.nCopies(12, sigmaC));
  }

  /** σ_m = 0.5·m °C (January 0.5 ... December 6.0), so a wrong month gives a different path. */
  private static List<Double> sigmaHalfMonthNumber() {
    List<Double> sigmas = new ArrayList<>();
    for (int m = 1; m <= 12; m++) {
      sigmas.add(0.5 * m);
    }
    return sigmas;
  }

  /** A harmonic mean with a trend: S = 10 + 0.03y − 7 cos − 2 sin + 0.5 cos2 + 0.3 sin2. */
  private static SeasonalMean harmonicMean() {
    return new SeasonalMean(FIRST_DAY, 10, 0.03, -7, -2, 0.5, 0.3);
  }

  private static HddContract contract(
      ContractType type,
      YearMonth first,
      YearMonth last,
      double strikeHddDegC,
      double tickGbpPerDegC,
      OptionalDouble capGbp,
      OptionalInt decimals) {
    return HddContract.of(type, first, last, strikeHddDegC, tickGbpPerDegC, capGbp, decimals);
  }

  private static HddContract januaryCall(double strikeHddDegC, OptionalDouble capGbp) {
    YearMonth jan = YearMonth.of(2024, 1);
    return contract(ContractType.CALL, jan, jan, strikeHddDegC, 20.0, capGbp, OptionalInt.empty());
  }

  /**
   * Rebuilds one path as spec 007 pins it: z0 first, X0 = σ(month of the day before accrual) / √(1
   * − φ²) · z0, then for each accrual day in date order X_i = φ·X_{i−1} + σ_m(i)·z_i, T_i =
   * S(date_i) + X_i, DailyTemp(date, T, T).
   */
  private static List<DailyTemp> rebuildPath(
      OuModel m, HddContract seasonContract, RandomGenerator rng) {
    LocalDate start = seasonContract.accrualStart();
    double phi = m.ar1Phi();
    double x =
        m.sigmaC(start.minusDays(1).getMonth()) / Math.sqrt(1 - phi * phi) * rng.nextGaussian();
    List<DailyTemp> days = new ArrayList<>();
    for (LocalDate d = start; !d.isAfter(seasonContract.accrualEndInclusive()); d = d.plusDays(1)) {
      x = phi * x + m.sigmaC(d.getMonth()) * rng.nextGaussian();
      double t = m.seasonal().meanTempC(d) + x;
      days.add(new DailyTemp(d, t, t));
    }
    return days;
  }

  private static double mean(double[] v) {
    double sum = 0;
    for (double x : v) {
      sum += x;
    }
    return sum / v.length;
  }

  /** Two-pass sample standard deviation (n − 1); 0.0 for one value. */
  private static double sampleSd(double[] v) {
    if (v.length < 2) {
      return 0.0;
    }
    double mean = mean(v);
    double ss = 0;
    for (double x : v) {
      ss += (x - mean) * (x - mean);
    }
    return Math.sqrt(ss / (v.length - 1));
  }

  /** Hyndman–Fan type 7: h = (n − 1)p, x[⌊h⌋] + (h − ⌊h⌋)(x[⌊h⌋+1] − x[⌊h⌋]) on sorted values. */
  private static double quantileType7(double[] values, double p) {
    double[] x = values.clone();
    Arrays.sort(x);
    double h = (x.length - 1) * p;
    int lo = (int) Math.floor(h);
    if (lo + 1 >= x.length) {
      return x[x.length - 1];
    }
    return x[lo] + (h - lo) * (x[lo + 1] - x[lo]);
  }

  /** Var[Σ X_i] for a stationary AR(1): σ² / (1 − φ²) · Σ_i Σ_j φ^|i−j| (spec 007 AC5). */
  private static double theoreticalVar(int n, double phi, double sigmaC) {
    double sum = 0;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        sum += Math.pow(phi, Math.abs(i - j));
      }
    }
    return sigmaC * sigmaC / (1 - phi * phi) * sum;
  }

  // --- test helpers checked against hand values ---

  @Test
  void ac6_quantileHelper_type7HandValues() {
    // [1, 2, 3, 4]: p = 0.05 -> h = 0.15 -> 1.15; p = 0.5 -> h = 1.5 -> 2.5; p = 0.95 -> 3.85
    double[] v = {4, 2, 3, 1};
    assertEquals(1.15, quantileType7(v, 0.05), 1e-12);
    assertEquals(2.5, quantileType7(v, 0.5), 1e-12);
    assertEquals(3.85, quantileType7(v, 0.95), 1e-12);
  }

  @Test
  void ac5_theoreticalVarHelper_specHandValue() {
    // spec 007 AC5: N = 2, φ = 0.5, σ = 2 -> (4 / 0.75) · (2 + 2 · 0.5) = 16.0
    assertEquals(16.0, theoreticalVar(2, 0.5, 2.0), 1e-12);
  }

  // --- AC4: σ = 0 -> every path identical, index = Σ max(0, base − S) ---

  @Test
  void ac4_zeroSigmaConstantMean12_everyPathIndex186() {
    // base 18, S = 12 -> 6.0 °C·day per day; January 31 days -> 186.0; call K 100 tick 20 -> 1720
    OuModel m = model(constantMean(12.0), 0.8, 0.0);
    OuSimulationResult r =
        OuSimulation.price(m, januaryCall(100.0, OptionalDouble.empty()), 2025, 1000, 1L);

    assertEquals(31, r.accrualDays());
    assertEquals(186.0, r.meanIndexHddDegC(), 1e-12);
    assertEquals(0.0, r.sdIndexHddDegC(), 1e-12);
    assertEquals(186.0, r.indexQ05HddDegC(), 1e-12);
    assertEquals(186.0, r.indexQ50HddDegC(), 1e-12);
    assertEquals(186.0, r.indexQ95HddDegC(), 1e-12);
    assertEquals(1720.0, r.expectedPayoffGbp(), 1e-9);
    assertEquals(0.0, r.payoffStdDevGbp(), 1e-12);
    assertEquals(0.0, r.stdErrorGbp(), 1e-12);
    assertEquals(1720.0, r.minPayoffGbp(), 1e-9);
    assertEquals(1720.0, r.maxPayoffGbp(), 1e-9);
    assertEquals(2025, r.targetSeasonYear());
    assertEquals(1000, r.paths());
    assertEquals(1L, r.seed());
  }

  @Test
  void ac4_zeroSigmaHarmonicTrendNovMar_indexIsHandSum() {
    // S with trend and harmonics extrapolated to Nov 2023 - Mar 2024 (152 days, incl. 29 Feb);
    // expected Σ max(0, 18 − S(t)) written out independently of SeasonalMean
    OuModel m = model(harmonicMean(), 0.8, 0.0);
    HddContract c =
        contract(
            ContractType.CALL,
            YearMonth.of(1991, 11),
            YearMonth.of(1992, 3),
            0.0,
            1.0,
            OptionalDouble.empty(),
            OptionalInt.empty());
    double expected = 0;
    for (LocalDate d = LocalDate.of(2023, 11, 1);
        !d.isAfter(LocalDate.of(2024, 3, 31));
        d = d.plusDays(1)) {
      double y = ChronoUnit.DAYS.between(FIRST_DAY, d) / 365.25;
      double w = 2 * Math.PI * d.getDayOfYear() / 365.25;
      double s =
          10
              + 0.03 * y
              - 7 * Math.cos(w)
              - 2 * Math.sin(w)
              + 0.5 * Math.cos(2 * w)
              + 0.3 * Math.sin(2 * w);
      expected += Math.max(0, 18 - s);
    }

    OuSimulationResult r = OuSimulation.price(m, c, 2023, 50, 3L);

    assertEquals(152, r.accrualDays());
    assertEquals(expected, r.meanIndexHddDegC(), 1e-9);
    assertEquals(expected, r.indexQ05HddDegC(), 1e-9);
    assertEquals(expected, r.indexQ95HddDegC(), 1e-9);
    assertEquals(0.0, r.sdIndexHddDegC(), 1e-9);
    assertEquals(expected, r.expectedPayoffGbp(), 1e-9); // strike 0, tick 1
    assertEquals(r.minPayoffGbp(), r.maxPayoffGbp(), 1e-9);
  }

  // --- AC5: swap, constant σ, no HDD floor -> E and Var of the index ---

  @Test
  void ac5_swapFarBelowBase_meanAndVarianceWithinFourMcStandardErrors() {
    // S = −20, base 18 -> daily HDD = 38 − X_i; X_i stationary sd 2 / 0.6 = 3.3, so the floor
    // at 0 (X > 38) never binds. Feb 2023: N = 28 days.
    // E[index] = 28 · 38 = 1064; Var[index] = theoreticalVar(28, 0.8, 2) ≈ 2356.4.
    int paths = 200_000;
    double phi = 0.8;
    double sigmaC = 2.0;
    OuModel m = model(constantMean(-20.0), phi, sigmaC);
    YearMonth feb = YearMonth.of(2023, 2);
    HddContract swap =
        contract(
            ContractType.SWAP, feb, feb, 1000.0, 1.0, OptionalDouble.empty(), OptionalInt.empty());

    OuSimulationResult r = OuSimulation.price(m, swap, 2023, paths, 2023L);

    double meanIndex = 28 * 38.0;
    double var = theoreticalVar(28, phi, sigmaC);
    assertEquals(28, r.accrualDays());
    // MC standard error of the mean: √(Var / P)
    assertEquals(meanIndex, r.meanIndexHddDegC(), 4 * Math.sqrt(var / paths));
    // MC standard error of the sample variance of normal values: Var · √(2 / P)
    double sampleVar = r.sdIndexHddDegC() * r.sdIndexHddDegC();
    assertEquals(var, sampleVar, 4 * var * Math.sqrt(2.0 / paths));
    // swap, tick 1, no cap: payoff = index − 1000 on every path
    assertEquals(r.meanIndexHddDegC() - 1000.0, r.expectedPayoffGbp(), 1e-9);
    assertEquals(r.sdIndexHddDegC(), r.payoffStdDevGbp(), 1e-9);
    assertEquals(r.payoffStdDevGbp() / Math.sqrt(paths), r.stdErrorGbp(), 1e-12);
  }

  // --- AC6: reproducible; draw order pinned ---

  @Test
  void ac6_sameInputsSameSeed_bitIdenticalResults() {
    OuModel m = model(harmonicMean(), 0.8, sigmaHalfMonthNumber());
    HddContract c = januaryCall(400.0, OptionalDouble.empty());
    OuSimulationResult first = OuSimulation.price(m, c, 2024, 5000, 99L);
    OuSimulationResult second = OuSimulation.price(m, c, 2024, 5000, 99L);
    // record equals compares double components bit for bit (Double.compare)
    assertEquals(first, second);
  }

  @Test
  void ac6_differentSeed_expectedPayoffDiffers() {
    OuModel m = model(harmonicMean(), 0.8, sigmaHalfMonthNumber());
    HddContract c = januaryCall(400.0, OptionalDouble.empty());
    OuSimulationResult a = OuSimulation.price(m, c, 2024, 5000, 99L);
    OuSimulationResult b = OuSimulation.price(m, c, 2024, 5000, 100L);
    assertTrue(a.expectedPayoffGbp() > 0, () -> "expected a non-zero payoff: " + a);
    assertNotEquals(a.expectedPayoffGbp(), b.expectedPayoffGbp());
    assertEquals(100L, b.seed());
  }

  @Test
  void ac6_fourPathsDecFeb_matchRebuiltPathsAndStatistics() {
    // Dec 2023 - Feb 2024 (31 + 31 + 29 = 91 days); X0 uses November's σ (5.5), each day its own
    // month's σ. The four paths are rebuilt with the same generator, in the pinned draw order.
    OuModel m = model(harmonicMean(), 0.7, sigmaHalfMonthNumber());
    HddContract swap =
        contract(
            ContractType.SWAP,
            YearMonth.of(2000, 12),
            YearMonth.of(2001, 2),
            1200.0,
            10.0,
            OptionalDouble.empty(),
            OptionalInt.empty());
    int paths = 4;
    long seed = 2024L;

    OuSimulationResult r = OuSimulation.price(m, swap, 2023, paths, seed);

    HddContract season = swap.forSeason(2023);
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
    double[] index = new double[paths];
    double[] payoff = new double[paths];
    for (int p = 0; p < paths; p++) {
      index[p] = SettlementIndex.indexHddDegC(season, DailyTemps.of(rebuildPath(m, season, rng)));
      payoff[p] = HddPayoff.payoffGbp(season, index[p]);
    }

    assertEquals(91, r.accrualDays());
    assertEquals(mean(index), r.meanIndexHddDegC(), 1e-9);
    assertEquals(sampleSd(index), r.sdIndexHddDegC(), 1e-9);
    assertEquals(quantileType7(index, 0.05), r.indexQ05HddDegC(), 1e-9);
    assertEquals(quantileType7(index, 0.50), r.indexQ50HddDegC(), 1e-9);
    assertEquals(quantileType7(index, 0.95), r.indexQ95HddDegC(), 1e-9);
    assertEquals(mean(payoff), r.expectedPayoffGbp(), 1e-9);
    assertEquals(sampleSd(payoff), r.payoffStdDevGbp(), 1e-9);
    assertEquals(sampleSd(payoff) / Math.sqrt(paths), r.stdErrorGbp(), 1e-9);
    assertEquals(Arrays.stream(payoff).min().orElseThrow(), r.minPayoffGbp(), 1e-9);
    assertEquals(Arrays.stream(payoff).max().orElseThrow(), r.maxPayoffGbp(), 1e-9);
    assertEquals(2023, r.targetSeasonYear());
    assertEquals(paths, r.paths());
    assertEquals(seed, r.seed());
  }

  @Test
  void ac6_onePath_matchesRebuiltPathWithZeroSpread() {
    OuModel m = model(harmonicMean(), 0.8, sigmaHalfMonthNumber());
    HddContract c = januaryCall(300.0, OptionalDouble.empty());
    OuSimulationResult r = OuSimulation.price(m, c, 2024, 1, 5L);

    HddContract season = c.forSeason(2024);
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(5L);
    double index = SettlementIndex.indexHddDegC(season, DailyTemps.of(rebuildPath(m, season, rng)));

    assertEquals(index, r.meanIndexHddDegC(), 1e-9);
    assertEquals(index, r.indexQ05HddDegC(), 1e-9);
    assertEquals(index, r.indexQ95HddDegC(), 1e-9);
    assertEquals(HddPayoff.payoffGbp(season, index), r.expectedPayoffGbp(), 1e-9);
    // n − 1 sd is undefined for one path; the result reports 0.0
    assertEquals(0.0, r.sdIndexHddDegC());
    assertEquals(0.0, r.payoffStdDevGbp());
    assertEquals(0.0, r.stdErrorGbp());
  }

  // --- AC7: cap and settlement rounding as in SettlementIndex / HddPayoff ---

  @Test
  void ac7_cappedCallBindingCap_maxEqualsCapAndAllPayoffsWithin() {
    // S = 5 -> mean index 31 · 13 = 403; sd ≈ √theoreticalVar(31, 0.8, 3) ≈ 77.
    // Call K 400, tick 20, cap 1000 binds above index 450 (about 27% of paths).
    OuModel m = model(constantMean(5.0), 0.8, 3.0);
    OuSimulationResult capped =
        OuSimulation.price(m, januaryCall(400.0, OptionalDouble.of(1000.0)), 2024, 10_000, 7L);
    OuSimulationResult uncapped =
        OuSimulation.price(m, januaryCall(400.0, OptionalDouble.empty()), 2024, 10_000, 7L);

    assertTrue(uncapped.maxPayoffGbp() > 1000.0, () -> "cap does not bind: " + uncapped);
    assertEquals(1000.0, capped.maxPayoffGbp());
    assertTrue(capped.minPayoffGbp() >= 0.0, () -> "min " + capped.minPayoffGbp());
    assertTrue(
        capped.minPayoffGbp() <= capped.expectedPayoffGbp()
            && capped.expectedPayoffGbp() <= capped.maxPayoffGbp(),
        () -> "min <= mean <= max violated: " + capped);
    assertTrue(capped.expectedPayoffGbp() < uncapped.expectedPayoffGbp());
    // same seed, same paths: the index distribution is unaffected by the cap
    assertEquals(uncapped.meanIndexHddDegC(), capped.meanIndexHddDegC());
  }

  @Test
  void ac7_dailyHddOneDecimal_s12_34_index176_7() {
    // σ = 0, S = 12.34 -> daily HDD 5.66 -> rounds half-up to 5.7; 31 · 5.7 = 176.7
    OuModel m = model(constantMean(12.34), 0.8, 0.0);
    YearMonth jan = YearMonth.of(2024, 1);
    HddContract rounded =
        contract(ContractType.CALL, jan, jan, 0.0, 1.0, OptionalDouble.empty(), OptionalInt.of(1));
    OuSimulationResult r = OuSimulation.price(m, rounded, 2024, 100, 1L);
    assertEquals(176.7, r.meanIndexHddDegC(), 1e-9);
    assertEquals(176.7, r.indexQ50HddDegC(), 1e-9);
  }

  @Test
  void ac7_noRounding_s12_34_index175_46() {
    // 31 · 5.66 = 175.46
    OuModel m = model(constantMean(12.34), 0.8, 0.0);
    OuSimulationResult r =
        OuSimulation.price(m, januaryCall(0.0, OptionalDouble.empty()), 2024, 100, 1L);
    assertEquals(175.46, r.meanIndexHddDegC(), 1e-9);
  }

  // --- AC8: leap target season simulates 29 February ---

  @Test
  void ac8_februaryTargetSeason2024_simulates29Days() {
    // σ = 0, S = 12 -> 6.0 per day: 29 · 6 = 174.0
    OuModel m = model(constantMean(12.0), 0.8, 0.0);
    YearMonth feb = YearMonth.of(2023, 2);
    HddContract c =
        contract(
            ContractType.CALL, feb, feb, 0.0, 1.0, OptionalDouble.empty(), OptionalInt.empty());

    OuSimulationResult leap = OuSimulation.price(m, c, 2024, 10, 1L);
    assertEquals(29, leap.accrualDays());
    assertEquals(174.0, leap.meanIndexHddDegC(), 1e-12);

    OuSimulationResult common = OuSimulation.price(m, c, 2023, 10, 1L);
    assertEquals(28, common.accrualDays());
    assertEquals(168.0, common.meanIndexHddDegC(), 1e-12);
  }

  @Test
  void ac8_novMarTargetCrossingYearEnd_152Days() {
    // Nov 2023 - Mar 2024: 30 + 31 + 31 + 29 + 31 = 152 days; 152 · 6 = 912
    OuModel m = model(constantMean(12.0), 0.8, 0.0);
    HddContract c =
        contract(
            ContractType.CALL,
            YearMonth.of(2010, 11),
            YearMonth.of(2011, 3),
            0.0,
            1.0,
            OptionalDouble.empty(),
            OptionalInt.empty());
    OuSimulationResult r = OuSimulation.price(m, c, 2023, 10, 1L);
    assertEquals(152, r.accrualDays());
    assertEquals(912.0, r.meanIndexHddDegC(), 1e-12);
  }

  // --- AC9: invalid arguments name the argument ---

  @ParameterizedTest(name = "[{index}] paths={0} -> IAE")
  @ValueSource(ints = {0, -1, 1_000_001, Integer.MIN_VALUE})
  void ac9_pathsOutsideRange_throwsNamingPaths(int paths) {
    OuModel m = model(constantMean(12.0), 0.8, 1.0);
    HddContract c = januaryCall(100.0, OptionalDouble.empty());
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> OuSimulation.price(m, c, 2024, paths, 1L));
    assertMessageContains(ex, "paths");
    assertMessageContains(ex, String.valueOf(paths));
  }

  @Test
  void ac9_nullArguments_throwNullPointerExceptionNamingArgument() {
    OuModel m = model(constantMean(12.0), 0.8, 1.0);
    HddContract c = januaryCall(100.0, OptionalDouble.empty());
    assertMessageContains(
        assertThrows(NullPointerException.class, () -> OuSimulation.price(null, c, 2024, 10, 1L)),
        "model");
    assertMessageContains(
        assertThrows(NullPointerException.class, () -> OuSimulation.price(m, null, 2024, 10, 1L)),
        "contract");
  }

  @ParameterizedTest(name = "[{index}] January targetSeasonYear={0} -> IAE")
  @ValueSource(ints = {Integer.MAX_VALUE, Integer.MIN_VALUE, 1_000_000_000, -1_000_000_000})
  void ac9_targetSeasonOutsideLocalDateRange_throwsNamingTargetSeasonYear(int targetSeasonYear) {
    OuModel m = model(constantMean(12.0), 0.8, 1.0);
    HddContract c = januaryCall(100.0, OptionalDouble.empty());
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> OuSimulation.price(m, c, targetSeasonYear, 10, 1L));
    assertMessageContains(ex, "targetSeasonYear");
    assertMessageContains(ex, String.valueOf(targetSeasonYear));
  }

  @Test
  void ac9_novMarSeasonEndingPastMaxYear_throwsNamingTargetSeasonYear() {
    // starts in 999,999,999 (the last LocalDate year) but ends in March 1,000,000,000
    OuModel m = model(constantMean(12.0), 0.8, 1.0);
    HddContract c =
        contract(
            ContractType.CALL,
            YearMonth.of(2010, 11),
            YearMonth.of(2011, 3),
            0.0,
            1.0,
            OptionalDouble.empty(),
            OptionalInt.empty());
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> OuSimulation.price(m, c, 999_999_999, 10, 1L));
    assertMessageContains(ex, "targetSeasonYear");
    assertMessageContains(ex, "999999999");
  }
}
