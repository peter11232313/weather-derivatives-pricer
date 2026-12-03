package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalDouble;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 007 amendment A, AC1 to AC3 and the exact-fit rule, for {@link OuYearlyEffect}. */
class OuYearlyEffectTest {

  /** Known-answer tolerance (amendment A AC1). */
  private static final double TOL = 1e-12;

  private static final LocalDate MODEL_FIRST = LocalDate.of(1991, 1, 1);
  private static final LocalDate MODEL_LAST = LocalDate.of(2022, 12, 31);
  private static final OuFitDiagnostics DIAGNOSTICS =
      new OuFitDiagnostics(0, 0, OptionalDouble.empty());

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  private static OuModel model(double phi, List<Double> sigmas) {
    return new OuModel(
        new SeasonalMean(MODEL_FIRST, 10.0, 0, 0, 0, 0, 0), MODEL_LAST, phi, sigmas, DIAGNOSTICS);
  }

  private static OuModel model(double phi, double sigmaC) {
    return model(phi, Collections.nCopies(12, sigmaC));
  }

  /** σ²/(1 − φ²)·[n + 2Σ_{k=1}^{n−1}(n − k)φ^k]/n², the stationary closed form (constant σ). */
  private static double closedForm(int n, double phi, double sigmaC) {
    double sum = n;
    for (int k = 1; k < n; k++) {
      sum += 2.0 * (n - k) * Math.pow(phi, k);
    }
    return sigmaC * sigmaC / (1 - phi * phi) * sum / ((double) n * n);
  }

  /** Seasons {@code estimate} must use: in the window and with every accrual day present. */
  private static List<HddContract> usableSeasons(
      DailyTemps temps, OuFitWindow window, HddContract contract) {
    List<HddContract> out = new ArrayList<>();
    for (int y = window.firstDay().getYear(); y <= window.lastDay().getYear(); y++) {
      HddContract s = contract.forSeason(y);
      if (s.accrualStart().isBefore(window.firstDay())
          || s.accrualEndInclusive().isAfter(window.lastDay())) {
        continue;
      }
      boolean complete = true;
      for (LocalDate d = s.accrualStart(); !d.isAfter(s.accrualEndInclusive()); d = d.plusDays(1)) {
        complete &= temps.find(d).isPresent();
      }
      if (complete) {
        out.add(s);
      }
    }
    return out;
  }

  private static double seasonMeanX(OuModel m, DailyTemps temps, HddContract s) {
    double sum = 0.0;
    int n = 0;
    for (LocalDate d = s.accrualStart(); !d.isAfter(s.accrualEndInclusive()); d = d.plusDays(1)) {
      sum += temps.get(d).meanTempC() - m.seasonal().meanTempC(d);
      n++;
    }
    return sum / n;
  }

  private static double sampleVariance(double[] v) {
    double mean = 0.0;
    for (double x : v) {
      mean += x;
    }
    mean /= v.length;
    double ss = 0.0;
    for (double x : v) {
      ss += (x - mean) * (x - mean);
    }
    return ss / (v.length - 1);
  }

  private static OuFitWindow fitWindow(OuModel m) {
    return new OuFitWindow(m.seasonal().firstDay(), m.lastDay());
  }

  // --- AC1: AR-implied variance, known answers ---

  @Test
  void amendmentA_ac1_constantSigma2Phi05TwoDays_exactly4() {
    // Spec: σ²/(1 − φ²)·(2 + 2φ)/4 = 4/0.75 · 3/4 = 4.0
    OuModel m = model(0.5, 2.0);
    double v =
        OuYearlyEffect.arImpliedVarianceC2(m, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 2));
    assertEquals(4.0, v, TOL);
  }

  @Test
  void amendmentA_ac1_phiZero31Days_sigmaSquaredOver31() {
    // φ = 0: the 31 days are independent, Var(X̄) = σ²/31 = 4/31
    OuModel m = model(0.0, 2.0);
    double v =
        OuYearlyEffect.arImpliedVarianceC2(m, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
    assertEquals(4.0 / 31.0, v, TOL);
  }

  static Stream<Arguments> closedFormCases() {
    return Stream.of(0.0, 0.5, 0.8, -0.3)
        .flatMap(phi -> IntStream.rangeClosed(1, 60).mapToObj(n -> Arguments.of(phi, n)));
  }

  @ParameterizedTest(name = "[{index}] phi {0}, n {1}")
  @MethodSource("closedFormCases")
  void amendmentA_ac1_constantSigma_recursionEqualsClosedForm(double phi, int n) {
    OuModel m = model(phi, 2.0);
    LocalDate first = LocalDate.of(2023, 11, 15);
    double v = OuYearlyEffect.arImpliedVarianceC2(m, first, first.plusDays(n - 1));
    assertEquals(closedForm(n, phi, 2.0), v, TOL);
  }

  @Test
  void amendmentA_ac1_startStationaryInMonthBeforeFirstDay_decemberSigma() {
    // σ_Dec = 2, every other month 1, φ = 0.5, the single day 1 January:
    // V_0 = 2²/(1 − 0.25) = 16/3 (December, the day before), V_1 = 0.25·16/3 + 1² = 7/3.
    // A start in January's σ would give 0.25·4/3 + 1 = 4/3 instead.
    List<Double> sigmas = new ArrayList<>(Collections.nCopies(12, 1.0));
    sigmas.set(Month.DECEMBER.ordinal(), 2.0);
    OuModel m = model(0.5, sigmas);
    double v =
        OuYearlyEffect.arImpliedVarianceC2(m, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 1));
    assertEquals(7.0 / 3.0, v, TOL);
  }

  @Test
  void amendmentA_ac1_monthlySigmaNovMar_equalsIndependentReference() {
    // Monthly σ across a year end and a leap February: the test's own recursion.
    OuModel m = YearlyEffectFixtures.trueModel(MODEL_FIRST, MODEL_LAST);
    LocalDate first = LocalDate.of(2023, 11, 1);
    LocalDate last = LocalDate.of(2024, 3, 31);
    assertEquals(
        YearlyEffectFixtures.referenceArImpliedVarianceC2(m, first, last),
        OuYearlyEffect.arImpliedVarianceC2(m, first, last),
        TOL);
  }

  // --- Estimate: the definition, on a January fixture with a yearly effect (red guard) ---

  @Test
  void amendmentA_estimate_januaryTenSeasons_countVariancesAndSigmaFollowDefinition() {
    HddContract jan = BacktestFixtures.januaryCall();
    LocalDate first = LocalDate.of(2001, 1, 1);
    LocalDate last = LocalDate.of(2010, 12, 31);
    DailyTemps temps = DailyTemps.of(YearlyEffectFixtures.simulatedDays(first, last, jan, 1.0));
    OuModel m = OuModelFit.fit(temps, first, last);
    OuFitWindow window = new OuFitWindow(first, last);

    OuYearlyEffect e = OuYearlyEffect.estimate(m, temps, window, jan);

    List<HddContract> seasons = usableSeasons(temps, window, jan);
    assertEquals(10, seasons.size(), "fixture: Jan 2001..2010 all usable");
    assertEquals(10, e.seasonCount(), "seasonCount");
    double[] xbar = new double[seasons.size()];
    double arSum = 0.0;
    for (int i = 0; i < xbar.length; i++) {
      HddContract s = seasons.get(i);
      xbar[i] = seasonMeanX(m, temps, s);
      arSum +=
          YearlyEffectFixtures.referenceArImpliedVarianceC2(
              m, s.accrualStart(), s.accrualEndInclusive());
    }
    double observed = sampleVariance(xbar);
    double ar = arSum / xbar.length;
    assertTrue(e.observedVarianceC2().isPresent(), "observedVarianceC2 present");
    assertTrue(e.arImpliedVarianceC2().isPresent(), "arImpliedVarianceC2 present");
    assertEquals(observed, e.observedVarianceC2().getAsDouble(), TOL, "observedVarianceC2");
    assertEquals(ar, e.arImpliedVarianceC2().getAsDouble(), TOL, "arImpliedVarianceC2");
    assertEquals(Math.sqrt(Math.max(0.0, observed - ar)), e.sigmaUC(), TOL, "sigmaUC");
  }

  // --- AC2: estimate on 60 simulated years ---

  private static final LocalDate AC2_FIRST = LocalDate.of(1960, 1, 1);
  private static final LocalDate AC2_LAST = LocalDate.of(2019, 12, 31);

  /** Mean true AR-implied variance V over the 59 Nov–Mar seasons 1960..2018. */
  private static double trueMeanArImpliedNovMar(HddContract novMar) {
    OuModel truth = YearlyEffectFixtures.trueModel(AC2_FIRST, AC2_LAST);
    double sum = 0.0;
    for (int y = 1960; y <= 2018; y++) {
      HddContract s = novMar.forSeason(y);
      sum +=
          YearlyEffectFixtures.referenceArImpliedVarianceC2(
              truth, s.accrualStart(), s.accrualEndInclusive());
    }
    return sum / 59;
  }

  @Test
  void amendmentA_ac2_sixtyYearsSigmaU1NovMar_estimateWithinThreeStandardErrors() {
    // Seeds X_SEED / U_SEED fixed before the first run: if this fails, escalate, do not reseed.
    HddContract novMar = BacktestFixtures.novMarCall();
    DailyTemps temps =
        DailyTemps.of(YearlyEffectFixtures.simulatedDays(AC2_FIRST, AC2_LAST, novMar, 1.0));
    OuModel m = OuModelFit.fit(temps, AC2_FIRST, AC2_LAST);

    OuYearlyEffect e =
        OuYearlyEffect.estimate(m, temps, new OuFitWindow(AC2_FIRST, AC2_LAST), novMar);

    assertEquals(59, e.seasonCount(), "Nov-Mar 1960..2018");
    // observed ~ (σ_U² + V)·χ²_58/58: SE(observed) = (1 + V)·√(2/58); delta method on
    // σ̂_U = √(observed − V): SE(σ̂_U) = SE(observed)/(2σ_U), σ_U = 1.
    double v = trueMeanArImpliedNovMar(novMar);
    double se = (1 + v) * Math.sqrt(2.0 / 58) / 2;
    assertTrue(
        Math.abs(e.sigmaUC() - 1.0) <= 3 * se,
        () -> "sigmaUC " + e.sigmaUC() + " not within 1 ± 3·" + se + " (V = " + v + "): " + e);
  }

  @Test
  void amendmentA_ac2_sixtyYearsSigmaU0NovMar_sigmaUSquaredWithinThreeSeOfObservedVariance() {
    // Seed fixed before the first run (planner finding 5): if this fails, escalate.
    HddContract novMar = BacktestFixtures.novMarCall();
    DailyTemps temps =
        DailyTemps.of(YearlyEffectFixtures.simulatedDays(AC2_FIRST, AC2_LAST, novMar, 0.0));
    OuModel m = OuModelFit.fit(temps, AC2_FIRST, AC2_LAST);

    OuYearlyEffect e =
        OuYearlyEffect.estimate(m, temps, new OuFitWindow(AC2_FIRST, AC2_LAST), novMar);

    assertEquals(59, e.seasonCount(), "Nov-Mar 1960..2018");
    assertTrue(e.observedVarianceC2().isPresent(), "observedVarianceC2 present");
    // SE(observed variance) = V·√(2/58) under the true model with σ_U = 0
    double v = trueMeanArImpliedNovMar(novMar);
    double bound = 3 * v * Math.sqrt(2.0 / 58);
    double sigmaU2 = e.sigmaUC() * e.sigmaUC();
    assertTrue(
        sigmaU2 <= bound,
        () -> "sigmaUC² " + sigmaU2 + " above 3·SE " + bound + " (V = " + v + "): " + e);
  }

  // --- AC3: seasons used ---

  @Test
  void amendmentA_ac3_oneSeasonMissingOneDay_seasonCountOneLower() {
    HddContract jan = BacktestFixtures.januaryCall();
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(2010, 12, 31);
    List<DailyTemp> days = YearlyEffectFixtures.simulatedDays(first, last, jan, 1.0);
    DailyTemps full = DailyTemps.of(days);
    DailyTemps gap = DailyTemps.of(BacktestFixtures.without(days, LocalDate.of(2005, 1, 15)));
    OuModel mFull = OuModelFit.fit(full, first, last);
    OuModel mGap = OuModelFit.fit(gap, first, last);

    OuYearlyEffect eFull = OuYearlyEffect.estimate(mFull, full, fitWindow(mFull), jan);
    OuYearlyEffect eGap = OuYearlyEffect.estimate(mGap, gap, fitWindow(mGap), jan);

    assertEquals(20, eFull.seasonCount(), "Jan 1991..2010");
    assertEquals(19, eGap.seasonCount(), "Jan 2005 lacks 2005-01-15");
  }

  @Test
  void amendmentA_ac3_novMarWindow1991To2023_seasonCrossingWindowEndNotUsed_32Seasons() {
    // Data run to 2024-03-31, so season 2023 (Nov 2023..Mar 2024) has every day but ends after
    // the window: only the window excludes it. Seasons 1991..2022 remain: 32.
    HddContract novMar = BacktestFixtures.novMarCall();
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(2023, 12, 31);
    DailyTemps temps =
        DailyTemps.of(
            YearlyEffectFixtures.simulatedDays(first, LocalDate.of(2024, 3, 31), novMar, 1.0));
    OuModel m = OuModelFit.fit(temps, first, last);

    OuYearlyEffect e = OuYearlyEffect.estimate(m, temps, new OuFitWindow(first, last), novMar);

    assertEquals(32, e.seasonCount());
  }

  @Test
  void amendmentA_ac3_nineUsableSeasons_sigmaUExactlyZeroCountNine() {
    HddContract jan = BacktestFixtures.januaryCall();
    LocalDate first = LocalDate.of(2001, 1, 1);
    LocalDate last = LocalDate.of(2009, 12, 31);
    DailyTemps temps = DailyTemps.of(YearlyEffectFixtures.simulatedDays(first, last, jan, 1.0));
    OuModel m = OuModelFit.fit(temps, first, last);

    OuYearlyEffect e = OuYearlyEffect.estimate(m, temps, new OuFitWindow(first, last), jan);

    assertEquals(9, e.seasonCount(), "seasonCount");
    assertEquals(0.0, e.sigmaUC(), 0.0, "fewer than MIN_SEASONS gives sigmaUC exactly 0");
    assertTrue(e.observedVarianceC2().isPresent(), "observedVarianceC2 reported with 9 seasons");
    assertTrue(e.arImpliedVarianceC2().isPresent(), "arImpliedVarianceC2 reported with 9 seasons");
  }

  @Test
  void amendmentA_ac3_windowNotModelsFitWindow_throwsNamingWindow() {
    HddContract jan = BacktestFixtures.januaryCall();
    LocalDate first = LocalDate.of(2001, 1, 1);
    LocalDate last = LocalDate.of(2010, 12, 31);
    DailyTemps temps = DailyTemps.of(YearlyEffectFixtures.simulatedDays(first, last, jan, 1.0));
    OuModel m = OuModelFit.fit(temps, first, last);
    OuFitWindow other = new OuFitWindow(LocalDate.of(2002, 1, 1), last);

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> OuYearlyEffect.estimate(m, temps, other, jan));

    assertMessageContains(ex, "2002-01-01");
  }

  // --- AC8 / planner finding 6: exact-fit rule ---

  @Test
  void amendmentA_ac8_flat12JanuaryCall_sigmaUExactlyZero_simulateUnchanged() {
    LocalDate first = LocalDate.of(2001, 1, 1);
    LocalDate last = LocalDate.of(2010, 12, 31);
    List<DailyTemp> flat = new ArrayList<>();
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      flat.add(new DailyTemp(d, 16.0, 8.0)); // T = 12 °C every day
    }
    DailyTemps temps = DailyTemps.of(flat);
    HddContract jan = BacktestFixtures.januaryCall();
    OuModel m = OuModelFit.fit(temps, first, last);

    OuYearlyEffect e = OuYearlyEffect.estimate(m, temps, new OuFitWindow(first, last), jan);

    assertEquals(10, e.seasonCount(), "seasonCount");
    assertEquals(0.0, e.sigmaUC(), 0.0, "exact fit gives sigmaUC exactly 0");
    assertTrue(e.observedVarianceC2().isPresent(), "observedVarianceC2 still reported");
    OuSimulationPaths with = OuSimulation.simulate(m, jan, 2011, 1_000, 5L, e);
    OuSimulationPaths without = OuSimulation.simulate(m, jan, 2011, 1_000, 5L);
    assertEquals(without.result(), with.result());
    assertArrayEquals(without.sortedIndexHddDegC(), with.sortedIndexHddDegC());
  }
}
