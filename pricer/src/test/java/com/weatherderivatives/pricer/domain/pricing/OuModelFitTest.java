package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.junit.jupiter.api.Test;

/** Spec 007 acceptance criteria for {@link OuModelFit} (AC1, AC2, AC3). */
class OuModelFitTest {

  // AC2 true parameters (spec 007)
  private static final double A = 10.0;
  private static final double B = 0.03;
  private static final double C1 = -7.0;
  private static final double S1 = -2.0;
  private static final double C2 = 0.5;
  private static final double S2 = 0.3;
  private static final double PHI = 0.8;

  /** AC2: σ_m = 2.0 + 0.5·cos(2π(m − 1)/12) °C. */
  private static double trueSigmaC(Month month) {
    return 2.0 + 0.5 * Math.cos(2 * Math.PI * (month.getValue() - 1) / 12.0);
  }

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  /** The six seasonal regressors [1, y, cos 2πτ, sin 2πτ, cos 4πτ, sin 4πτ] (spec 007). */
  private static double[] regressors(LocalDate firstDay, LocalDate date) {
    double y = ChronoUnit.DAYS.between(firstDay, date) / 365.25;
    double tau = date.getDayOfYear() / 365.25;
    return new double[] {
      1.0,
      y,
      Math.cos(2 * Math.PI * tau),
      Math.sin(2 * Math.PI * tau),
      Math.cos(4 * Math.PI * tau),
      Math.sin(4 * Math.PI * tau)
    };
  }

  /** S(t) with the AC2 coefficients, written out independently of {@link SeasonalMean}. */
  private static double trueSeasonalC(LocalDate firstDay, LocalDate date) {
    double[] r = regressors(firstDay, date);
    return A * r[0] + B * r[1] + C1 * r[2] + S1 * r[3] + C2 * r[4] + S2 * r[5];
  }

  /** Every day in {@code first..last}: Tmax/Tmin = S(t) ± 3, no noise. */
  private static List<DailyTemp> noiseFree(LocalDate first, LocalDate last) {
    List<DailyTemp> days = new ArrayList<>();
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      double s = trueSeasonalC(first, d);
      days.add(new DailyTemp(d, s + 3.0, s - 3.0));
    }
    return days;
  }

  /**
   * Every day in {@code first..last} from the AC2 model: T = S(t) + X_t, X_t = φ·X_{t−1} +
   * σ_m(t)·ε_t, X on the first day drawn from N(0, σ_jan² / (1 − φ²)); Tmax/Tmin = T ± 2. The
   * trend's y counts from {@code first}.
   */
  private static List<DailyTemp> simulated(LocalDate first, LocalDate last, long seed) {
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
    List<DailyTemp> days = new ArrayList<>();
    double x = trueSigmaC(first.getMonth()) / Math.sqrt(1 - PHI * PHI) * rng.nextGaussian();
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      if (!d.equals(first)) {
        x = PHI * x + trueSigmaC(d.getMonth()) * rng.nextGaussian();
      }
      double t = trueSeasonalC(first, d) + x;
      days.add(new DailyTemp(d, t + 2.0, t - 2.0));
    }
    return days;
  }

  private static long daysInclusive(LocalDate first, LocalDate last) {
    return ChronoUnit.DAYS.between(first, last) + 1;
  }

  private static void assertWithinFourSe(String name, double truth, double fitted, double se) {
    assertTrue(
        Math.abs(fitted - truth) <= 4 * se,
        () ->
            name
                + ": fitted "
                + fitted
                + " vs truth "
                + truth
                + " differs by "
                + Math.abs(fitted - truth) / se
                + " standard errors (se "
                + se
                + ")");
  }

  /** Gauss–Jordan inverse with partial pivoting (test only; small, well-conditioned matrices). */
  private static double[][] invert(double[][] m) {
    int p = m.length;
    double[][] a = new double[p][2 * p];
    for (int i = 0; i < p; i++) {
      System.arraycopy(m[i], 0, a[i], 0, p);
      a[i][p + i] = 1.0;
    }
    for (int col = 0; col < p; col++) {
      int pivot = col;
      for (int r = col + 1; r < p; r++) {
        if (Math.abs(a[r][col]) > Math.abs(a[pivot][col])) {
          pivot = r;
        }
      }
      double[] tmp = a[col];
      a[col] = a[pivot];
      a[pivot] = tmp;
      double div = a[col][col];
      for (int k = 0; k < 2 * p; k++) {
        a[col][k] /= div;
      }
      for (int r = 0; r < p; r++) {
        if (r != col) {
          double f = a[r][col];
          for (int k = 0; k < 2 * p; k++) {
            a[r][k] -= f * a[col][k];
          }
        }
      }
    }
    double[][] inv = new double[p][p];
    for (int i = 0; i < p; i++) {
      System.arraycopy(a[i], p, inv[i], 0, p);
    }
    return inv;
  }

  // --- AC1: noise-free series -> every coefficient to 1e-9 ---

  @Test
  void ac1_noiseFreeSeries1991To2000_recoversEveryCoefficient() {
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(2000, 12, 31);
    OuModel m = OuModelFit.fit(DailyTemps.of(noiseFree(first, last)), first, last);

    SeasonalMean s = m.seasonal();
    assertEquals(first, s.firstDay());
    assertEquals(A, s.interceptC(), 1e-9, "a");
    assertEquals(B, s.trendDegCPerYear(), 1e-9, "b");
    assertEquals(C1, s.cos1C(), 1e-9, "c1");
    assertEquals(S1, s.sin1C(), 1e-9, "s1");
    assertEquals(C2, s.cos2C(), 1e-9, "c2");
    assertEquals(S2, s.sin2C(), 1e-9, "s2");
    assertEquals(last, m.lastDay());
    // 10 years with 1992, 1996 and 2000 leap (2000 is divisible by 400): 3653 days, one run
    assertEquals(3653, m.diagnostics().dayCount());
    assertEquals(3652, m.diagnostics().pairCount());
  }

  @Test
  void ac1_noiseFreeSeries_phiZeroSigmasZeroAutocorrelationEmpty() {
    // X_t is rounding noise only, so the fit reports no persistence and no volatility.
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(2000, 12, 31);
    OuModel m = OuModelFit.fit(DailyTemps.of(noiseFree(first, last)), first, last);

    assertEquals(0.0, m.ar1Phi(), 1e-9, "ar1Phi");
    for (Month month : Month.values()) {
      assertEquals(0.0, m.sigmaC(month), 1e-9, month.toString());
    }
    assertTrue(
        m.diagnostics().residualLag1Autocorrelation().isEmpty(),
        () -> "expected empty autocorrelation but was " + m.diagnostics());
  }

  // --- AC2: 40 simulated years -> each parameter within 4 standard errors ---

  @Test
  void ac2_fortySimulatedYearsSeed42_eachParameterWithinFourStandardErrors() {
    LocalDate first = LocalDate.of(1981, 1, 1);
    LocalDate last = LocalDate.of(2020, 12, 31);
    // Seed fixed before the first run (spec 007 AC2): if this fails, escalate, do not reseed.
    List<DailyTemp> days = simulated(first, last, 42L);
    OuModel m = OuModelFit.fit(DailyTemps.of(days), first, last);

    int n = days.size();
    assertEquals(14_610, n); // 40 x 365 + 10 leap days
    assertEquals(n, m.diagnostics().dayCount());
    assertEquals(n - 1, m.diagnostics().pairCount());

    // φ: OLS AR(1) standard error √((1 − φ²) / n_pairs) = √(0.36 / 14609) ≈ 0.0050
    double phiSe = Math.sqrt((1 - PHI * PHI) / (n - 1));
    assertWithinFourSe("ar1Phi", PHI, m.ar1Phi(), phiSe);

    // σ_m: the sample sd of n_m normal residuals has standard error σ_m / √(2(n_m − 1)).
    // n_m = residuals whose day is in month m: every day but the first (no predecessor).
    for (Month month : Month.values()) {
      long nm =
          days.stream()
              .filter(d -> d.date().getMonth() == month && !d.date().equals(first))
              .count();
      double sigma = trueSigmaC(month);
      assertWithinFourSe(
          "sigma " + month, sigma, m.sigmaC(month), sigma / Math.sqrt(2.0 * (nm - 1)));
    }

    // Seasonal coefficients: OLS with AR(1) errors whose correlation time (~5 days) is short
    // against the regressors' periods (>= 182 days), so Var(beta) ≈ ω² (X'X)^-1 with the long-run
    // variance ω² = σ̄² / (1 − φ)², σ̄² = mean over the fit days of σ_m(t)² (≈ 4.125).
    double meanSigmaSq = 0;
    double[][] xtx = new double[6][6];
    for (DailyTemp d : days) {
      double sigma = trueSigmaC(d.date().getMonth());
      meanSigmaSq += sigma * sigma / n;
      double[] r = regressors(first, d.date());
      for (int i = 0; i < 6; i++) {
        for (int j = 0; j < 6; j++) {
          xtx[i][j] += r[i] * r[j];
        }
      }
    }
    double longRunVar = meanSigmaSq / ((1 - PHI) * (1 - PHI));
    double[][] inv = invert(xtx);
    SeasonalMean s = m.seasonal();
    double[] truth = {A, B, C1, S1, C2, S2};
    double[] fitted = {
      s.interceptC(), s.trendDegCPerYear(), s.cos1C(), s.sin1C(), s.cos2C(), s.sin2C()
    };
    String[] names = {"a", "b", "c1", "s1", "c2", "s2"};
    for (int j = 0; j < 6; j++) {
      assertWithinFourSe(names[j], truth[j], fitted[j], Math.sqrt(longRunVar * inv[j][j]));
    }

    // AR(1) residuals of a correctly specified model are white: r1 has standard error 1/√n.
    OptionalDouble r1 = m.diagnostics().residualLag1Autocorrelation();
    assertTrue(r1.isPresent(), "residualLag1Autocorrelation empty");
    assertWithinFourSe("residual lag-1 autocorrelation", 0.0, r1.getAsDouble(), 1 / Math.sqrt(n));
  }

  // --- AC3: gaps break AR pairs; shortfalls throw naming the shortfall ---

  @Test
  void ac3_oneWeekGap_pairCountIsDayCountMinusRuns() {
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    List<DailyTemp> days = new ArrayList<>(simulated(first, last, 7L));
    LocalDate gapStart = LocalDate.of(1992, 6, 1);
    LocalDate gapEnd = LocalDate.of(1992, 6, 7);
    days.removeIf(d -> !d.date().isBefore(gapStart) && !d.date().isAfter(gapEnd));

    OuModel m = OuModelFit.fit(DailyTemps.of(days), first, last);

    // 1461 days - 7 = 1454 in two runs (before and after the gap) -> 1452 pairs
    assertEquals(1454, m.diagnostics().dayCount());
    assertEquals(1454 - 2, m.diagnostics().pairCount());
  }

  @Test
  void ac3_dataOutsideWindow_ignored() {
    // series runs half a year past both ends; only 1991..1994 is fitted, as one run
    List<DailyTemp> days = simulated(LocalDate.of(1990, 7, 1), LocalDate.of(1995, 6, 30), 11L);
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    OuModel m = OuModelFit.fit(DailyTemps.of(days), first, last);

    assertEquals(1461, m.diagnostics().dayCount());
    assertEquals(1460, m.diagnostics().pairCount());
    assertEquals(first, m.seasonal().firstDay());
    assertEquals(last, m.lastDay());
  }

  @Test
  void ac3_exactly1095Days_fits() {
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = first.plusDays(1094);
    OuModel m = OuModelFit.fit(DailyTemps.of(simulated(first, last, 3L)), first, last);
    assertEquals(1095, m.diagnostics().dayCount());
  }

  @Test
  void ac3_1094DayWindow_throwsNamingCountAndMinimum() {
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = first.plusDays(1093);
    assertEquals(1094, daysInclusive(first, last));
    DailyTemps temps = DailyTemps.of(simulated(first, last, 3L));
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> OuModelFit.fit(temps, first, last));
    assertMessageContains(ex, "1094");
    assertMessageContains(ex, "1095");
  }

  @Test
  void ac3_longWindowButOnly1094DaysPresent_throwsNamingCount() {
    // 1100-day window with 6 days missing: the minimum counts days present, not the window
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = first.plusDays(1099);
    List<DailyTemp> days = new ArrayList<>(simulated(first, last, 3L));
    Set<LocalDate> missing = new HashSet<>();
    for (int k = 0; k < 6; k++) {
      missing.add(LocalDate.of(1992, 5, 10).plusDays(10L * k));
    }
    days.removeIf(d -> missing.contains(d.date()));
    DailyTemps temps = DailyTemps.of(days);
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> OuModelFit.fit(temps, first, last));
    assertMessageContains(ex, "1094");
    assertMessageContains(ex, "1095");
  }

  @Test
  void ac3_februaryWithTenResiduals_throwsNamingMonthAndCount() {
    // 1991..1994 with February kept only for 1992-02-01..10: 10 residuals (Feb 1 pairs with
    // Jan 31); 1461 - 113 + 10 = 1358 days, enough overall
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    List<DailyTemp> days = new ArrayList<>(simulated(first, last, 5L));
    days.removeIf(d ->
        d.date().getMonth() == Month.FEBRUARY
            && !(d.date().getYear() == 1992 && d.date().getDayOfMonth() <= 10));
    DailyTemps temps = DailyTemps.of(days);
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> OuModelFit.fit(temps, first, last));
    assertMessageContains(ex, "FEBRUARY");
    assertMessageContains(ex, "10");
  }

  @Test
  void ac3_februaryDaysWithoutPairs_countsResidualsNotDays() {
    // Only odd February days kept: 57 February days, but a residual needs the previous day, so
    // only the four Feb 1sts (after Jan 31) give one -> 4 residuals < 20; 1405 days overall
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    List<DailyTemp> days = new ArrayList<>(simulated(first, last, 5L));
    days.removeIf(d -> d.date().getMonth() == Month.FEBRUARY && d.date().getDayOfMonth() % 2 == 0);
    DailyTemps temps = DailyTemps.of(days);
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> OuModelFit.fit(temps, first, last));
    assertMessageContains(ex, "FEBRUARY");
    assertMessageContains(ex, "4");
  }

  @Test
  void ac3_firstDayAfterLastDay_throwsNamingBothDates() {
    LocalDate first = LocalDate.of(1995, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    DailyTemps temps = DailyTemps.of(noiseFree(LocalDate.of(1991, 1, 1), last));
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> OuModelFit.fit(temps, first, last));
    assertMessageContains(ex, "1995-01-01");
    assertMessageContains(ex, "1994-12-31");
  }

  @Test
  void ac3_nullArguments_throwNullPointerExceptionNamingArgument() {
    LocalDate first = LocalDate.of(1991, 1, 1);
    LocalDate last = LocalDate.of(1994, 12, 31);
    DailyTemps temps = DailyTemps.of(noiseFree(first, last));
    assertMessageContains(
        assertThrows(NullPointerException.class, () -> OuModelFit.fit(null, first, last)), "temps");
    assertMessageContains(
        assertThrows(NullPointerException.class, () -> OuModelFit.fit(temps, null, last)),
        "firstDay");
    assertMessageContains(
        assertThrows(NullPointerException.class, () -> OuModelFit.fit(temps, first, null)),
        "lastDay");
  }
}
