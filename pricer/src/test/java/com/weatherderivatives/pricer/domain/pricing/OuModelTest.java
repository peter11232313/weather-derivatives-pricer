package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 007: validation and accessors of the fitted {@link OuModel}. */
class OuModelTest {

  private static final LocalDate FIRST_DAY = LocalDate.of(1991, 1, 1);
  private static final LocalDate LAST_DAY = LocalDate.of(2000, 12, 31);
  private static final SeasonalMean SEASONAL =
      new SeasonalMean(FIRST_DAY, 10, 0.03, -7, -2, 0.5, 0.3);
  private static final OuFitDiagnostics DIAGNOSTICS =
      new OuFitDiagnostics(3653, 3652, OptionalDouble.of(0.01));

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  /** σ_m = m (January 1.0 ... December 12.0), so each month is distinguishable. */
  private static List<Double> sigmaByMonthNumber() {
    List<Double> sigmas = new ArrayList<>();
    for (int m = 1; m <= 12; m++) {
      sigmas.add((double) m);
    }
    return sigmas;
  }

  private static OuModel model(double phi, List<Double> sigmas) {
    return new OuModel(SEASONAL, LAST_DAY, phi, sigmas, DIAGNOSTICS);
  }

  private static IllegalArgumentException assertIae(Executable executable) {
    return assertThrows(IllegalArgumentException.class, executable);
  }

  @Test
  void ac2_sigmaByMonth_readsCalendarMonth() {
    OuModel m = model(0.8, sigmaByMonthNumber());
    for (Month month : Month.values()) {
      assertEquals(month.getValue(), m.sigmaC(month), 0.0, month.toString());
    }
  }

  @Test
  void ac2_meanReversion_isMinusLnPhi() {
    // κ = -ln 0.8 = ln 1.25 = 0.2231435513142097 (Python math.log)
    OptionalDouble kappa = model(0.8, sigmaByMonthNumber()).meanReversionPerDay();
    assertTrue(kappa.isPresent(), "meanReversionPerDay empty");
    assertEquals(0.2231435513142097, kappa.getAsDouble(), 1e-15);
  }

  @ParameterizedTest(name = "[{index}] phi={0} -> no mean-reversion speed")
  @ValueSource(doubles = {0.0, -0.0, -0.5})
  void ac2_phiNotPositive_meanReversionEmpty(double phi) {
    assertTrue(model(phi, sigmaByMonthNumber()).meanReversionPerDay().isEmpty());
  }

  @ParameterizedTest(name = "[{index}] ar1Phi={0} -> IAE")
  @ValueSource(doubles = {1.0, -1.0, 1.5, Double.NaN, Double.POSITIVE_INFINITY})
  void ac2_phiOutsideOpenUnitInterval_throwsNamingFieldAndValue(double phi) {
    IllegalArgumentException ex = assertIae(() -> model(phi, sigmaByMonthNumber()));
    assertMessageContains(ex, "ar1Phi");
    assertMessageContains(ex, String.valueOf(phi));
  }

  @ParameterizedTest(name = "[{index}] {0} monthly sigmas -> IAE")
  @ValueSource(ints = {0, 11, 13})
  void ac2_notTwelveSigmas_throwsNamingFieldAndCount(int count) {
    List<Double> sigmas = Collections.nCopies(count, 1.0);
    IllegalArgumentException ex = assertIae(() -> model(0.8, sigmas));
    assertMessageContains(ex, "monthlySigmaC");
    assertMessageContains(ex, String.valueOf(count));
  }

  @ParameterizedTest(name = "[{index}] March sigma={0} -> IAE")
  @ValueSource(doubles = {-0.5, Double.NaN, Double.POSITIVE_INFINITY})
  void ac2_negativeOrNonFiniteSigma_throwsNamingFieldAndValue(double sigma) {
    List<Double> sigmas = sigmaByMonthNumber();
    sigmas.set(2, sigma);
    IllegalArgumentException ex = assertIae(() -> model(0.8, sigmas));
    assertMessageContains(ex, "monthlySigmaC");
    assertMessageContains(ex, String.valueOf(sigma));
  }

  @Test
  void ac4_zeroSigmas_accepted() {
    OuModel m = model(0.8, Collections.nCopies(12, 0.0));
    assertEquals(0.0, m.sigmaC(Month.JULY), 0.0);
  }

  @Test
  void ac2_lastDayBeforeFirstDay_throwsNamingLastDay() {
    IllegalArgumentException ex =
        assertIae(() ->
            new OuModel(
                SEASONAL, LocalDate.of(1990, 12, 31), 0.8, sigmaByMonthNumber(), DIAGNOSTICS));
    assertMessageContains(ex, "lastDay");
    assertMessageContains(ex, "1990-12-31");
  }

  @Test
  void ac3_pairCountAboveDayCount_throwsNamingPairCount() {
    IllegalArgumentException ex =
        assertIae(() ->
            new OuModel(
                SEASONAL,
                LAST_DAY,
                0.8,
                sigmaByMonthNumber(),
                new OuFitDiagnostics(10, 11, OptionalDouble.empty())));
    assertMessageContains(ex, "pairCount");
    assertMessageContains(ex, "11");
  }

  @Test
  void ac2_nullComponents_throwNullPointerExceptionNamingField() {
    List<Double> sigmas = sigmaByMonthNumber();
    assertMessageContains(
        assertThrows(
            NullPointerException.class,
            () -> new OuModel(null, LAST_DAY, 0.8, sigmas, DIAGNOSTICS)),
        "seasonal");
    assertMessageContains(
        assertThrows(
            NullPointerException.class,
            () -> new OuModel(SEASONAL, null, 0.8, sigmas, DIAGNOSTICS)),
        "lastDay");
    assertMessageContains(
        assertThrows(
            NullPointerException.class,
            () -> new OuModel(SEASONAL, LAST_DAY, 0.8, null, DIAGNOSTICS)),
        "monthlySigmaC");
    assertMessageContains(
        assertThrows(
            NullPointerException.class, () -> new OuModel(SEASONAL, LAST_DAY, 0.8, sigmas, null)),
        "diagnostics");
  }

  @Test
  void ac2_sigmaList_isCopiedAndUnmodifiable() {
    List<Double> sigmas = sigmaByMonthNumber();
    OuModel m = model(0.8, sigmas);
    sigmas.set(0, 99.0);
    assertEquals(1.0, m.sigmaC(Month.JANUARY), 0.0);
    assertEquals(1.0, m.monthlySigmaC().get(0), 0.0);
    assertThrows(UnsupportedOperationException.class, () -> m.monthlySigmaC().set(0, 5.0));
  }

  @Test
  void review_sigmaCNullMonth_throwsNullPointerExceptionNamingMonth() {
    OuModel m = model(0.8, sigmaByMonthNumber());
    assertMessageContains(assertThrows(NullPointerException.class, () -> m.sigmaC(null)), "month");
  }
}
