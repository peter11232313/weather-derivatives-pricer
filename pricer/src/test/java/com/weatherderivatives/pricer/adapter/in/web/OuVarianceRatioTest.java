package com.weatherderivatives.pricer.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 006 amendment D, AC4: the OU variance ratio (sim / hist)² and its 0.8–1.2 band flag. */
class OuVarianceRatioTest {

  /** Spec tolerance for a non-exact ratio. */
  private static final double RATIO_TOL = 1e-12;

  @ParameterizedTest(name = "[{index}] sim {0}, hist {1} -> {2}")
  @CsvSource({
    // (3 / 2)² = 1.5² = 2.25 and (2 / 4)² = 0.5² = 0.25: dyadic, so exact in binary
    "3.0, 2.0, 2.25",
    "2.0, 4.0, 0.25",
    "5.0, 5.0, 1.0",
    "0.0, 4.0, 0.0",
  })
  void amendmentD_ac4_exactlyRepresentableSds_ratioExact(
      double simSd, double histSd, double ratio) {
    assertEquals(ratio, OuVarianceRatio.ratio(simSd, histSd));
  }

  @Test
  void amendmentD_ac4_nonDyadicSds_ratioIsSquaredQuotientWithinTolerance() {
    Double ratio = OuVarianceRatio.ratio(1.7, 1.3);

    assertNotNull(ratio);
    assertEquals(Math.pow(1.7 / 1.3, 2), ratio, RATIO_TOL);
  }

  @Test
  void amendmentD_ac4_tinyEqualSds_ratioOneNotNaN() {
    // 1e-200² underflows to 0, so sim² / hist² would be 0 / 0; the ratio of the sds is exactly 1
    assertEquals(1.0, OuVarianceRatio.ratio(1e-200, 1e-200));
  }

  @ParameterizedTest(name = "[{index}] sim {0}, hist 0 -> null")
  @ValueSource(doubles = {0.0, 3.0})
  void amendmentD_ac4_historicalSdZero_ratioNull(double simSd) {
    assertNull(OuVarianceRatio.ratio(simSd, 0.0));
  }

  @ParameterizedTest(name = "[{index}] {0} inside the band")
  @ValueSource(doubles = {0.8, 1.0, 1.2})
  void amendmentD_ac4_ratioAtOrInsideBandEdges_withinBandTrue(double ratio) {
    assertTrue(OuVarianceRatio.withinBand(ratio), () -> "ratio " + ratio);
  }

  @Test
  void amendmentD_ac4_ratioJustOutsideBand_withinBandFalse() {
    assertFalse(OuVarianceRatio.withinBand(Math.nextDown(0.8)), "just below 0.8");
    assertFalse(OuVarianceRatio.withinBand(Math.nextUp(1.2)), "just above 1.2");
    assertFalse(OuVarianceRatio.withinBand(0.0), "0");
    assertFalse(OuVarianceRatio.withinBand(2.25), "2.25");
  }

  @Test
  void amendmentD_ac4_ratioNull_withinBandFalse() {
    assertFalse(OuVarianceRatio.withinBand(null));
  }
}
