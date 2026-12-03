package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.contract.HddPayoff;
import com.weatherderivatives.pricer.domain.contract.SettlementIndex;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.pricing.BurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitWindow;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationPaths;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuYearlyEffect;
import com.weatherderivatives.pricer.domain.pricing.SeasonOutcome;
import com.weatherderivatives.pricer.domain.pricing.YearlyEffectFixtures;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 008 AC1, AC2, AC7, AC8 and AC9 for {@link WalkForwardBacktest#run}. */
class WalkForwardBacktestTest {

  private static final int FIRST = 1991;
  private static final OuSettings OU = new OuSettings(500, 42L);

  /** Simulated 1991-01-01..2006-03-31, shared (immutable) by every test. */
  private static final List<DailyTemp> DAYS = BacktestFixtures.defaultDays();

  private static final DailyTemps TEMPS = DailyTemps.of(DAYS);

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  private static TargetOutcome target(BacktestResult result, int seasonYear) {
    return result.targets().stream()
        .filter(t -> t.seasonYear() == seasonYear)
        .findFirst()
        .orElseThrow(() -> new AssertionError("no target " + seasonYear));
  }

  private static double[] sortedIndices(List<SeasonOutcome> seasons) {
    return seasons.stream().mapToDouble(SeasonOutcome::indexHddDegC).sorted().toArray();
  }

  private static Forecast seasonBased(
      double payoffGbp, IndexDistributionResult r, double[] sortedTraining, double realised) {
    double q05 = OuSimulation.quantileType7(sortedTraining, 0.05);
    double q95 = OuSimulation.quantileType7(sortedTraining, 0.95);
    return new Forecast(
        payoffGbp,
        r.meanIndexHddDegC(),
        r.sdIndexHddDegC(),
        q05,
        q95,
        Crps.ensemble(sortedTraining.clone(), realised),
        q05 <= realised && realised <= q95);
  }

  private static Forecast normal(IndexDistributionResult r, double realised) {
    double mu = r.meanIndexHddDegC();
    double sigma = r.sdIndexHddDegC();
    double q05 = mu - 1.6449 * sigma;
    double q95 = mu + 1.6449 * sigma;
    return new Forecast(
        r.expectedPayoffGbp(),
        mu,
        sigma,
        q05,
        q95,
        Crps.normal(mu, sigma, realised),
        q05 <= realised && realised <= q95);
  }

  static Stream<Arguments> contracts() {
    return Stream.of(
        Arguments.of("Jan call K 400", BacktestFixtures.januaryCall()),
        Arguments.of("Nov-Mar call K 1800", BacktestFixtures.novMarCall()));
  }

  // --- AC1: target 2003 fitted on 1991..2002 only, equal to the direct calls ---

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_target2003_forecastsEqualDirectCallsOn1991To2002(String label, HddContract c) {
    BacktestResult result = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, OU);
    TargetOutcome t = target(result, 2003);

    HddContract season = c.forSeason(2003);
    double realised = SettlementIndex.indexHddDegC(season, TEMPS);
    assertEquals(realised, t.realisedIndexHddDegC(), "realised index");
    assertEquals(HddPayoff.payoffGbp(season, realised), t.realisedPayoffGbp(), "realised payoff");

    IndexDistributionResult plain = IndexDistributionAnalysis.run(c, TEMPS, FIRST, 2002);
    assertEquals(
        BurnAnalysis.run(c, TEMPS, FIRST, 2002).burnPriceGbp(),
        t.forecast(Method.BURN).orElseThrow().expectedPayoffGbp(),
        "BURN payoff equals BurnAnalysis");
    assertEquals(
        seasonBased(
            plain.burn().burnPriceGbp(), plain, sortedIndices(plain.burn().seasons()), realised),
        t.forecast(Method.BURN).orElseThrow(),
        "BURN");
    assertEquals(normal(plain, realised), t.forecast(Method.NORMAL).orElseThrow(), "NORMAL");

    IndexDistributionResult detrended =
        IndexDistributionAnalysis.runDetrended(c, TEMPS, FIRST, 2002, 2003);
    assertEquals(
        DetrendedBurnAnalysis.run(c, TEMPS, FIRST, 2002, 2003).burn().burnPriceGbp(),
        t.forecast(Method.DETRENDED_BURN).orElseThrow().expectedPayoffGbp(),
        "DETRENDED_BURN payoff equals DetrendedBurnAnalysis");
    assertEquals(
        seasonBased(
            detrended.burn().burnPriceGbp(),
            detrended,
            sortedIndices(detrended.burn().seasons()),
            realised),
        t.forecast(Method.DETRENDED_BURN).orElseThrow(),
        "DETRENDED_BURN");
    assertEquals(
        normal(detrended, realised),
        t.forecast(Method.DETRENDED_NORMAL).orElseThrow(),
        "DETRENDED_NORMAL");

    OuModel model = OuModelFit.fit(TEMPS, LocalDate.of(1991, 1, 1), LocalDate.of(2002, 12, 31));
    OuYearlyEffect effect =
        OuYearlyEffect.estimate(
            model, TEMPS, new OuFitWindow(LocalDate.of(1991, 1, 1), LocalDate.of(2002, 12, 31)), c);
    OuSimulationPaths paths = OuSimulation.simulate(model, c, 2003, 500, 42L + 2003, effect);
    OuSimulationResult r = OuSimulation.price(model, c, 2003, 500, 42L + 2003, effect);
    assertEquals(r, paths.result(), "simulate().result() equals price()");
    Forecast expectedOu =
        new Forecast(
            r.expectedPayoffGbp(),
            r.meanIndexHddDegC(),
            r.sdIndexHddDegC(),
            r.indexQ05HddDegC(),
            r.indexQ95HddDegC(),
            Crps.ensemble(paths.sortedIndexHddDegC(), realised),
            r.indexQ05HddDegC() <= realised && realised <= r.indexQ95HddDegC());
    // Record equals compares doubles with Double.compare: bit for bit.
    assertEquals(expectedOu, t.forecast(Method.OU).orElseThrow(), "OU");
  }

  @Test
  void ac1_targetsAndInputs_recordedInResult() {
    HddContract c = BacktestFixtures.januaryCall();
    BacktestResult result = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, OU);

    assertEquals(c, result.contract());
    assertEquals(FIRST, result.firstSeasonYear());
    assertEquals(2001, result.firstTargetSeasonYear());
    assertEquals(2003, result.lastTargetSeasonYear());
    assertEquals(Optional.of(OU), result.ou());
    assertEquals(
        List.of(2001, 2002, 2003),
        result.targets().stream().map(TargetOutcome::seasonYear).toList());
    assertEquals(List.of(Method.values()), new ArrayList<>(result.summaries().keySet()));
    for (TargetOutcome t : result.targets()) {
      assertEquals(List.of(Method.values()), new ArrayList<>(t.forecasts().keySet()));
    }
    assertEquals(3, result.summaries().get(Method.OU).targetCount());
  }

  // --- Spec 007 amendment A, AC7: OU uses a per-target yearly effect on its training window ---

  @Test
  void amendmentA_ac7_targets2001To2003_ouEqualsEstimatePlusSimulateOnTrainingWindow() {
    // Data with a true yearly effect σ_U = 1 °C on January, so the estimate matters.
    HddContract c = BacktestFixtures.januaryCall();
    DailyTemps temps =
        DailyTemps.of(
            YearlyEffectFixtures.simulatedDays(
                LocalDate.of(1991, 1, 1), LocalDate.of(2006, 3, 31), c, 1.0));

    BacktestResult result = WalkForwardBacktest.run(c, temps, FIRST, 2001, 2003, OU);

    for (int y = 2001; y <= 2003; y++) {
      OuFitWindow window = OuFitWindow.of(c, FIRST, y - 1, y);
      OuModel model = OuModelFit.fit(temps, window.firstDay(), window.lastDay());
      OuYearlyEffect effect = OuYearlyEffect.estimate(model, temps, window, c);
      // training Januaries 1991..y-1: 10, 11, 12 seasons, all usable
      assertEquals(y - FIRST, effect.seasonCount(), "seasonCount for target " + y);
      // a zero estimate would not show whether the effect reaches the forecast
      assertTrue(effect.sigmaUC() > 0, "fixture should give sigmaUC > 0 for target " + y);
      OuSimulationPaths paths = OuSimulation.simulate(model, c, y, 500, 42L + y, effect);
      OuSimulationResult r = paths.result();
      double realised = SettlementIndex.indexHddDegC(c.forSeason(y), temps);
      Forecast expectedOu =
          new Forecast(
              r.expectedPayoffGbp(),
              r.meanIndexHddDegC(),
              r.sdIndexHddDegC(),
              r.indexQ05HddDegC(),
              r.indexQ95HddDegC(),
              Crps.ensemble(paths.sortedIndexHddDegC(), realised),
              r.indexQ05HddDegC() <= realised && realised <= r.indexQ95HddDegC());
      assertEquals(
          expectedOu, target(result, y).forecast(Method.OU).orElseThrow(), "OU target " + y);
    }
  }

  // --- AC2: no look-ahead ---

  static Stream<Arguments> lookAheadCases() {
    return Stream.of(
        Arguments.of("Jan, target 2003", BacktestFixtures.januaryCall(), LocalDate.of(2003, 1, 1)),
        Arguments.of(
            "Nov-Mar, target 2003 (data to 2004-03-31)",
            BacktestFixtures.novMarCall(),
            LocalDate.of(2003, 11, 1)));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("lookAheadCases")
  void ac2_daysFromTargetAccrualStartAt50C_forecastsUnchangedRealisedChanges(
      String label, HddContract c, LocalDate targetAccrualStart) {
    List<DailyTemp> days =
        BacktestFixtures.simulatedDays(
            LocalDate.of(1991, 1, 1), LocalDate.of(2004, 3, 31), BacktestFixtures.DATA_SEED);
    DailyTemps original = DailyTemps.of(days);
    DailyTemps hot = DailyTemps.of(BacktestFixtures.hotFrom(days, targetAccrualStart, 50.0));

    TargetOutcome before =
        target(WalkForwardBacktest.run(c, original, FIRST, 2001, 2003, OU), 2003);
    TargetOutcome after = target(WalkForwardBacktest.run(c, hot, FIRST, 2001, 2003, OU), 2003);

    // The predictions must not see the target days; the scores (CRPS, inside90) compare them with
    // the realised index, so they are expected to change.
    assertEquals(before.forecasts().keySet(), after.forecasts().keySet());
    for (Method m : before.forecasts().keySet()) {
      Forecast b = before.forecast(m).orElseThrow();
      Forecast a = after.forecast(m).orElseThrow();
      String at = m + " prediction must not see the target days: ";
      assertEquals(b.expectedPayoffGbp(), a.expectedPayoffGbp(), at + "payoff");
      assertEquals(b.meanIndexHddDegC(), a.meanIndexHddDegC(), at + "mean");
      assertEquals(b.sdIndexHddDegC(), a.sdIndexHddDegC(), at + "sd");
      assertEquals(b.indexQ05HddDegC(), a.indexQ05HddDegC(), at + "q05");
      assertEquals(b.indexQ95HddDegC(), a.indexQ95HddDegC(), at + "q95");
      assertNotEquals(b.crpsHddDegC(), a.crpsHddDegC(), m + " CRPS must score the realised index");
    }
    // 50 °C is above the 18 °C base: the realised index drops to 0.
    assertEquals(0.0, after.realisedIndexHddDegC(), 0.0);
    assertNotEquals(before.realisedIndexHddDegC(), after.realisedIndexHddDegC());
  }

  // --- AC7: reproducible ---

  @Test
  void ac7_sameInputsAndSeed_bitIdenticalResults() {
    HddContract c = BacktestFixtures.novMarCall();

    BacktestResult a = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, OU);
    BacktestResult b = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, OU);

    assertEquals(a, b);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac7_targets2001To2005Versus2005Alone_same2005Outcome(String label, HddContract c) {
    TargetOutcome inRange = target(WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2005, OU), 2005);
    BacktestResult alone = WalkForwardBacktest.run(c, TEMPS, FIRST, 2005, 2005, OU);

    assertEquals(1, alone.targets().size());
    assertEquals(inRange, alone.targets().get(0));
  }

  // --- AC8: bad inputs ---

  @Test
  void ac8_nineTrainingSeasons_illegalArgumentNamingFirstTargetAndMinimum() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                WalkForwardBacktest.run(
                    BacktestFixtures.januaryCall(), TEMPS, FIRST, 2000, 2003, OU));
    assertMessageContains(e, "firstTargetSeasonYear");
    assertMessageContains(e, "2000");
    assertMessageContains(e, String.valueOf(WalkForwardBacktest.MIN_TRAINING_SEASONS));
  }

  @Test
  void ac8_exactlyTenTrainingSeasons_accepted() {
    BacktestResult result =
        WalkForwardBacktest.run(BacktestFixtures.januaryCall(), TEMPS, FIRST, 2001, 2001, null);

    assertEquals(10, WalkForwardBacktest.MIN_TRAINING_SEASONS);
    assertEquals(1, result.targets().size());
  }

  @Test
  void ac8_firstTargetAfterLastTarget_illegalArgumentNamingBothAndValues() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                WalkForwardBacktest.run(
                    BacktestFixtures.januaryCall(), TEMPS, FIRST, 2003, 2002, OU));
    assertMessageContains(e, "firstTargetSeasonYear");
    assertMessageContains(e, "lastTargetSeasonYear");
    assertMessageContains(e, "2003");
    assertMessageContains(e, "2002");
  }

  @Test
  void ac8_nullContract_nullPointerNamingContract() {
    NullPointerException e =
        assertThrows(
            NullPointerException.class,
            () -> WalkForwardBacktest.run(null, TEMPS, FIRST, 2001, 2003, OU));
    assertMessageContains(e, "contract");
  }

  @Test
  void ac8_seasonOutsideDateRange_illegalArgumentNamingArgument() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                WalkForwardBacktest.run(
                    BacktestFixtures.januaryCall(),
                    TEMPS,
                    -1_000_000_000,
                    -999_999_990,
                    -999_999_990,
                    null));
    assertMessageContains(e, "firstSeasonYear");
    assertMessageContains(e, "-1000000000");
  }

  @Test
  void ac8_nullTemps_nullPointerNamingTemps() {
    NullPointerException e =
        assertThrows(
            NullPointerException.class,
            () ->
                WalkForwardBacktest.run(
                    BacktestFixtures.januaryCall(), null, FIRST, 2001, 2003, OU));
    assertMessageContains(e, "temps");
  }

  static Stream<Arguments> missingDays() {
    return Stream.of(
        Arguments.of(
            "Jan, training season 1995",
            BacktestFixtures.januaryCall(),
            LocalDate.of(1995, 1, 15),
            "season 1995"),
        Arguments.of(
            "Jan, target season 2003",
            BacktestFixtures.januaryCall(),
            LocalDate.of(2003, 1, 20),
            "season 2003"),
        Arguments.of(
            "Nov-Mar, training season 1996 across the year end",
            BacktestFixtures.novMarCall(),
            LocalDate.of(1997, 1, 3),
            "season 1996"),
        Arguments.of(
            "Nov-Mar, target season 2003, leap day",
            BacktestFixtures.novMarCall(),
            LocalDate.of(2004, 2, 29),
            "season 2003"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("missingDays")
  void ac8_missingDay_temperatureDataExceptionNamingSeasonAndDate(
      String label, HddContract c, LocalDate missing, String season) {
    DailyTemps gappy = DailyTemps.of(BacktestFixtures.without(DAYS, missing));

    TemperatureDataException e =
        assertThrows(
            TemperatureDataException.class,
            () -> WalkForwardBacktest.run(c, gappy, FIRST, 2001, 2003, OU));
    assertMessageContains(e, season);
    assertMessageContains(e, missing.toString());
  }

  @Test
  void ac8_ouFitFails_temperatureDataExceptionNamingFitWindow() {
    // Only January days: every season-based method works, but the OU fit window has too few days.
    List<DailyTemp> januaries = DAYS.stream().filter(d -> d.date().getMonthValue() == 1).toList();
    DailyTemps temps = DailyTemps.of(januaries);
    HddContract c = BacktestFixtures.januaryCall();

    TemperatureDataException e =
        assertThrows(
            TemperatureDataException.class,
            () -> WalkForwardBacktest.run(c, temps, FIRST, 2001, 2001, OU));
    assertInstanceOf(IllegalArgumentException.class, e.getCause());
    assertMessageContains(e, "1991-01-01..2000-12-31");

    // Without OU the same data are enough.
    assertEquals(1, WalkForwardBacktest.run(c, temps, FIRST, 2001, 2001, null).targets().size());
  }

  // --- AC9: ou = null ---

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac9_ouNull_ouAbsentAndOtherMethodsUnchanged(String label, HddContract c) {
    BacktestResult withOu = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, OU);
    BacktestResult withoutOu = WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, null);
    List<Method> fourMethods =
        List.of(Method.BURN, Method.NORMAL, Method.DETRENDED_BURN, Method.DETRENDED_NORMAL);

    assertEquals(Optional.empty(), withoutOu.ou());
    assertEquals(fourMethods, new ArrayList<>(withoutOu.summaries().keySet()));
    assertFalse(withoutOu.summaries().containsKey(Method.OU));
    assertEquals(withOu.targets().size(), withoutOu.targets().size());
    for (int i = 0; i < withOu.targets().size(); i++) {
      TargetOutcome a = withOu.targets().get(i);
      TargetOutcome b = withoutOu.targets().get(i);
      assertEquals(a.seasonYear(), b.seasonYear());
      assertEquals(a.realisedIndexHddDegC(), b.realisedIndexHddDegC());
      assertEquals(a.realisedPayoffGbp(), b.realisedPayoffGbp());
      assertEquals(Optional.empty(), b.forecast(Method.OU), "OU forecast for " + b.seasonYear());
      assertEquals(fourMethods, new ArrayList<>(b.forecasts().keySet()));
      for (Method m : fourMethods) {
        assertEquals(a.forecast(m), b.forecast(m), m + " forecast for " + a.seasonYear());
      }
    }
    for (Map.Entry<Method, MethodSummary> e : withoutOu.summaries().entrySet()) {
      assertEquals(withOu.summaries().get(e.getKey()), e.getValue(), e.getKey() + " summary");
    }
  }
}
