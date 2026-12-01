package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Spec 008 AC5: {@link WalkForwardBacktest#summarise} known answers on hand-built targets. */
class BacktestSummaryTest {

  private static final double TOL = 1e-9;

  /**
   * One BURN forecast and one DETRENDED_NORMAL forecast for a target. BURN interval is [0, 10];
   * inside90 is set from it.
   */
  private static TargetOutcome target(
      int year,
      double realisedIndex,
      double realisedPayoff,
      double burnPayoff,
      double burnMeanIndex,
      double burnCrps,
      double detrendedNormalCrps) {
    Map<Method, Forecast> forecasts = new EnumMap<>(Method.class);
    forecasts.put(
        Method.BURN,
        new Forecast(
            burnPayoff,
            burnMeanIndex,
            4.0,
            0.0,
            10.0,
            burnCrps,
            0.0 <= realisedIndex && realisedIndex <= 10.0));
    forecasts.put(
        Method.DETRENDED_NORMAL,
        new Forecast(realisedPayoff, realisedIndex, 3.0, -1.0, 20.0, detrendedNormalCrps, true));
    return new TargetOutcome(year, realisedIndex, realisedPayoff, forecasts);
  }

  /**
   * Spec 008 AC5 data: predicted payoffs [100, 200], realised [80, 160]; intervals [0, 10],
   * realised 5 and 12; BURN CRPS [2, 5] and DETRENDED_NORMAL CRPS [1, 2], so differences [1, 3];
   * BURN mean index [6, 15], so index errors [1, 3].
   */
  private static List<TargetOutcome> twoTargets() {
    return List.of(
        target(2001, 5.0, 80.0, 100.0, 6.0, 2.0, 1.0),
        target(2002, 12.0, 160.0, 200.0, 15.0, 5.0, 2.0));
  }

  @Test
  void ac5_payoffErrors20And40_bias30StdError10Rmse31_6228() {
    MethodSummary s = WalkForwardBacktest.summarise(twoTargets(), Method.BURN);

    assertEquals(2, s.targetCount());
    // Spec 008 AC5: mean([20, 40]) = 30.
    assertEquals(30.0, s.payoffBiasGbp(), TOL);
    // sd([20, 40]) / √2 = 14.1421 / 1.4142 = 10.0.
    assertEquals(10.0, s.payoffBiasStdErrorGbp().orElseThrow(), TOL);
    // √((400 + 1600) / 2) = √1000 = 31.6228.
    assertEquals(Math.sqrt(1000.0), s.payoffRmseGbp(), TOL);
    assertEquals(31.6228, s.payoffRmseGbp(), 1e-4);
  }

  @Test
  void ac5_intervalZeroToTenRealised5And12_coverageHalfCountOne() {
    MethodSummary s = WalkForwardBacktest.summarise(twoTargets(), Method.BURN);

    assertEquals(1, s.insideCount());
    assertEquals(0.5, s.coverage90(), 0.0);
  }

  @Test
  void ac5_crpsDifferences1And3_pairedMean2StdError1() {
    MethodSummary s = WalkForwardBacktest.summarise(twoTargets(), Method.BURN);

    // Hand calculation: mean of BURN CRPS [2, 5] = 3.5.
    assertEquals(3.5, s.meanCrpsHddDegC(), TOL);
    // Spec 008 AC5: mean([1, 3]) = 2.0, sd([1, 3]) / √2 = 1.4142 / 1.4142 = 1.0.
    assertEquals(2.0, s.pairedCrpsDiffHddDegC(), TOL);
    assertEquals(1.0, s.pairedCrpsDiffStdErrorHddDegC().orElseThrow(), TOL);
  }

  @Test
  void ac5_indexErrors1And3_bias2StdError1() {
    MethodSummary s = WalkForwardBacktest.summarise(twoTargets(), Method.BURN);

    // Hand calculation: errors [6 − 5, 15 − 12] = [1, 3]; mean 2, sd √2 / √2 = 1.
    assertEquals(2.0, s.indexBiasHddDegC(), TOL);
    assertEquals(1.0, s.indexBiasStdErrorHddDegC().orElseThrow(), TOL);
  }

  @Test
  void ac5_detrendedNormalAgainstItself_pairedDiffZeroStdErrorZero() {
    MethodSummary s = WalkForwardBacktest.summarise(twoTargets(), Method.DETRENDED_NORMAL);

    assertEquals(0.0, s.pairedCrpsDiffHddDegC(), 0.0);
    assertEquals(0.0, s.pairedCrpsDiffStdErrorHddDegC().orElseThrow(), 0.0);
    // Its own mean CRPS: mean([1, 2]) = 1.5; predicted payoff = realised, so bias 0, RMSE 0.
    assertEquals(1.5, s.meanCrpsHddDegC(), TOL);
    assertEquals(0.0, s.payoffBiasGbp(), 0.0);
    assertEquals(0.0, s.payoffRmseGbp(), 0.0);
  }

  @Test
  void ac5_singleTarget_standardErrorsEmpty() {
    MethodSummary s =
        WalkForwardBacktest.summarise(
            List.of(target(2001, 12.0, 160.0, 200.0, 15.0, 5.0, 2.0)), Method.BURN);

    assertEquals(1, s.targetCount());
    assertEquals(40.0, s.payoffBiasGbp(), TOL);
    assertEquals(40.0, s.payoffRmseGbp(), TOL);
    assertEquals(3.0, s.indexBiasHddDegC(), TOL);
    assertEquals(3.0, s.pairedCrpsDiffHddDegC(), TOL);
    assertEquals(0, s.insideCount());
    assertEquals(0.0, s.coverage90(), 0.0);
    assertTrue(s.payoffBiasStdErrorGbp().isEmpty(), "payoff bias SE");
    assertTrue(s.indexBiasStdErrorHddDegC().isEmpty(), "index bias SE");
    assertTrue(s.pairedCrpsDiffStdErrorHddDegC().isEmpty(), "paired CRPS SE");
  }

  @Test
  void ac5_targetErrors_predictedMinusRealised() {
    TargetOutcome t = target(2002, 12.0, 160.0, 200.0, 15.0, 5.0, 2.0);

    assertEquals(40.0, t.payoffErrorGbp(Method.BURN), 0.0);
    assertEquals(3.0, t.indexErrorHddDegC(Method.BURN), 0.0);
  }
}
