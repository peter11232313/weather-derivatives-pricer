package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * Spec 007 seasonal mean S(t) = a + b·y + Σ_{k=1,2} [c_k cos(2πkτ) + s_k sin(2πkτ)], y = days since
 * the first fit day / 365.25, τ = day of year / 365.25.
 */
class SeasonalMeanTest {

  private static final LocalDate FIRST_DAY = LocalDate.of(1991, 1, 1);

  /** The AC2 coefficients: a = 10, b = 0.03, c1 = -7, s1 = -2, c2 = 0.5, s2 = 0.3. */
  private static final SeasonalMean AC2 = new SeasonalMean(FIRST_DAY, 10, 0.03, -7, -2, 0.5, 0.3);

  @Test
  void ac1_firstDay_yearsZeroTauOneDay() {
    // y = 0, τ = 1/365.25, 2πτ = 0.0172024: 10 - 7 x 0.9998520 - 2 x 0.0172016
    // + 0.5 x 0.9994082 + 0.3 x 0.0343981 = 3.4766561 (Python math, double precision)
    assertEquals(3.4766560794602768, AC2.meanTempC(FIRST_DAY), 1e-12);
  }

  @Test
  void ac1_leapDay_usesDayOfYear60AndYears424Over365_25() {
    // 1992-02-29: 424 days after 1991-01-01 -> y = 424/365.25; day of year 60 -> τ = 60/365.25
    assertEquals(4.754525393073145, AC2.meanTempC(LocalDate.of(1992, 2, 29)), 1e-12);
  }

  @Test
  void ac1_dayOfYear366_tauAboveOne() {
    // 1992-12-31: day of year 366 -> τ = 366/365.25; y = 730/365.25
    assertEquals(3.542312387472622, AC2.meanTempC(LocalDate.of(1992, 12, 31)), 1e-12);
  }

  @Test
  void ac1_interceptAndTrendOnly_fourYearsIs1461Days() {
    // 2000-01-01 + 1461 days = 2004-01-01 -> y = 1461/365.25 = 4 exactly: 10 + 4 x 0.25 = 11
    SeasonalMean trendOnly = new SeasonalMean(LocalDate.of(2000, 1, 1), 10, 0.25, 0, 0, 0, 0);
    assertEquals(11.0, trendOnly.meanTempC(LocalDate.of(2004, 1, 1)), 1e-12);
    assertEquals(10.0, trendOnly.meanTempC(LocalDate.of(2000, 1, 1)), 1e-12);
  }

  @Test
  void ac1_dateBeforeFirstDay_negativeYears() {
    // 1999-01-01 is 365 days before 2000-01-01: 10 + 0.25 x (-365/365.25)
    SeasonalMean trendOnly = new SeasonalMean(LocalDate.of(2000, 1, 1), 10, 0.25, 0, 0, 0, 0);
    assertEquals(10.0 - 0.25 * 365 / 365.25, trendOnly.meanTempC(LocalDate.of(1999, 1, 1)), 1e-12);
  }
}
