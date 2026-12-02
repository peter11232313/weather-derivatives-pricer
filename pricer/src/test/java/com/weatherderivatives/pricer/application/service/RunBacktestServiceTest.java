package com.weatherderivatives.pricer.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.application.port.in.RunBacktestCommand;
import com.weatherderivatives.pricer.application.port.in.RunBacktestCommand.OuOptions;
import com.weatherderivatives.pricer.application.port.in.RunBacktestResult;
import com.weatherderivatives.pricer.application.port.in.RunBacktestUseCase;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import com.weatherderivatives.pricer.domain.backtest.OuSettings;
import com.weatherderivatives.pricer.domain.backtest.WalkForwardBacktest;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Spec 006 amendment E through {@link RunBacktestService}, without Spring: the order of checks, the
 * exact messages, and parity with {@link WalkForwardBacktest#run}. Hand-written {@link
 * TemperatureSource} fakes as in {@code PriceContractServiceTest}.
 */
class RunBacktestServiceTest {

  private static final Map<String, String> LONDON_GBP = Map.of("london", "GBP");

  /** A source that fails the test if it is read. */
  private static final TemperatureSource MUST_NOT_READ =
      city -> {
        throw new AssertionError("the source must not be read, but was for: " + city);
      };

  /** Thrown by {@link #REACHES_LOAD}: the command passed every check that runs before the load. */
  private static final class LoadReached extends RuntimeException {
    private static final long serialVersionUID = 1L;

    LoadReached(String city) {
      super("load reached for " + city);
    }
  }

  private static final TemperatureSource REACHES_LOAD =
      city -> {
        throw new LoadReached(city);
      };

  private static final HddContract JAN = BacktestFixtures.januaryCall();

  private static RunBacktestService service(TemperatureSource source) {
    return new RunBacktestService(source, LONDON_GBP);
  }

  private static RunBacktestCommand command(
      String city, int first, int firstTarget, int lastTarget, Optional<OuOptions> ou) {
    return new RunBacktestCommand(city, JAN, first, firstTarget, lastTarget, ou);
  }

  private static Optional<OuOptions> ou(OptionalInt paths, OptionalLong seed) {
    return Optional.of(new OuOptions(paths, seed));
  }

  private static Optional<OuOptions> ou(int paths, long seed) {
    return ou(OptionalInt.of(paths), OptionalLong.of(seed));
  }

  private static final String MISSING_SEED = "missing required field: ou.seed";

  private static String pathsMessage(int paths) {
    return "ou.paths must be between 2 and 200000, got "
        + paths
        + " (one path has no standard error)";
  }

  private static String budgetMessage(long paths, long targets, int first, int last) {
    return "ou.paths * target seasons must be at most 500000, got "
        + paths
        + " * "
        + targets
        + " = "
        + paths * targets
        + " (targets "
        + first
        + ".."
        + last
        + "); lower ou.paths or the target range";
  }

  private static String fitYearsMessage(int first, int lastTarget, long years) {
    return "ou fit window firstSeasonYear..lastTargetSeasonYear - 1 ("
        + first
        + ".."
        + (lastTarget - 1)
        + ") spans "
        + years
        + " calendar years; at most 100 allowed";
  }

  private static InvalidRequestException invalid(TemperatureSource source, RunBacktestCommand c) {
    return assertThrows(InvalidRequestException.class, () -> service(source).run(c));
  }

  // --- AC1: parity with the library ------------------------------------------------------------

  @Test
  void ac1_withoutOu_backtestEqualsLibraryRun_cityAndCurrencySet() {
    DailyTemps temps = BacktestFixtures.defaultTemps();

    RunBacktestResult r =
        service(city -> temps).run(command("london", 1991, 2001, 2006, Optional.empty()));

    assertEquals("london", r.city());
    assertEquals("GBP", r.currency());
    assertEquals(WalkForwardBacktest.run(JAN, temps, 1991, 2001, 2006, null), r.backtest());
  }

  @Test
  void ac1_withOu_backtestEqualsLibraryRun_cityAndCurrencySet() {
    DailyTemps temps = BacktestFixtures.defaultTemps();

    RunBacktestResult r =
        service(city -> temps).run(command("london", 1991, 2001, 2004, ou(500, 7L)));

    assertEquals("london", r.city());
    assertEquals("GBP", r.currency());
    assertEquals(
        WalkForwardBacktest.run(JAN, temps, 1991, 2001, 2004, new OuSettings(500, 7L)),
        r.backtest());
  }

  // --- AC4: defaults and the budget -----------------------------------------------------------

  @Test
  void ac4_constants_valuesAsSpec() {
    assertEquals(20_000, RunBacktestUseCase.DEFAULT_BACKTEST_OU_PATHS);
    assertEquals(2, RunBacktestUseCase.MIN_BACKTEST_OU_PATHS);
    assertEquals(200_000, RunBacktestUseCase.MAX_BACKTEST_OU_PATHS);
    assertEquals(500_000, RunBacktestUseCase.MAX_BACKTEST_PATH_TARGETS);
    assertEquals(100, RunBacktestUseCase.MAX_BACKTEST_OU_FIT_YEARS);
  }

  @Test
  void ac4_ouWithoutPaths_runs20000Paths() {
    DailyTemps temps = BacktestFixtures.defaultTemps();

    RunBacktestResult r =
        service(city -> temps)
            .run(command("london", 1991, 2001, 2001, ou(OptionalInt.empty(), OptionalLong.of(7))));

    assertEquals(20_000, r.backtest().ou().orElseThrow().paths());
    assertEquals(7L, r.backtest().ou().orElseThrow().seed());
    assertEquals(
        WalkForwardBacktest.run(JAN, temps, 1991, 2001, 2001, new OuSettings(20_000, 7L)),
        r.backtest());
  }

  @Test
  void ac4_25TargetsTimes20000Paths_atBudget_reachesLoad() {
    RunBacktestCommand c = command("london", 2001, 2011, 2035, ou(20_000, 42L));

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).run(c));
  }

  @Test
  void ac4_26TargetsTimes20000Paths_overBudget_exactMessage_sourceNeverRead() {
    RunBacktestCommand c = command("london", 2001, 2011, 2036, ou(20_000, 42L));

    assertEquals(budgetMessage(20_000, 26, 2011, 2036), invalid(MUST_NOT_READ, c).getMessage());
    assertEquals(
        "ou.paths * target seasons must be at most 500000, got 20000 * 26 = 520000"
            + " (targets 2011..2036); lower ou.paths or the target range",
        invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac4_maxPathsTimesLargeTargetRange_productInLong_rejectedNamingFullProduct() {
    // 200000 * 20000 = 4,000,000,000 > 2^31: in int it wraps to -294,967,296 and would pass
    RunBacktestCommand c = command("london", 2001, 2011, 22_010, ou(200_000, 42L));

    InvalidRequestException e = invalid(MUST_NOT_READ, c);

    assertEquals(budgetMessage(200_000, 20_000, 2011, 22_010), e.getMessage());
    assertTrue(e.getMessage().contains("= 4000000000 "), e.getMessage());
  }

  // --- AC5: errors before the data are read ---------------------------------------------------

  @Test
  void ac5_firstTargetAfterLastTarget_libraryMessage_sourceNeverRead() {
    RunBacktestCommand c = command("london", 2001, 2012, 2011, Optional.empty());

    assertEquals(
        "firstTargetSeasonYear 2012 is after lastTargetSeasonYear 2011",
        invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac5_nineTrainingSeasons_libraryMessage_sourceNeverRead() {
    RunBacktestCommand c = command("london", 2001, 2010, 2012, Optional.empty());

    assertEquals(
        "firstTargetSeasonYear 2010 needs at least 10 training seasons from firstSeasonYear 2001"
            + " but has 9",
        invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac5_seasonOutsideDateRange_invalidRequestNamingArgument_sourceNeverRead() {
    RunBacktestCommand c = command("london", 2001, 2011, 1_000_000_000, Optional.empty());

    InvalidRequestException e = invalid(MUST_NOT_READ, c);

    assertTrue(e.getMessage().contains("lastTargetSeasonYear 1000000000"), e.getMessage());
    assertTrue(e.getMessage().contains("outside the supported date range"), e.getMessage());
  }

  @Test
  void ac5_ouWithoutSeed_seedMessage_sourceNeverRead() {
    RunBacktestCommand c =
        command("london", 2001, 2011, 2012, ou(OptionalInt.of(100), OptionalLong.empty()));

    assertEquals(MISSING_SEED, invalid(MUST_NOT_READ, c).getMessage());
  }

  static Stream<Arguments> pathsOutOfRange() {
    return Stream.of(Arguments.of(0), Arguments.of(1), Arguments.of(200_001));
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @MethodSource("pathsOutOfRange")
  void ac5_pathsOutOfRange_pathsMessage_sourceNeverRead(int paths) {
    RunBacktestCommand c = command("london", 2001, 2011, 2011, ou(paths, 42L));

    assertEquals(pathsMessage(paths), invalid(MUST_NOT_READ, c).getMessage());
  }

  static Stream<Arguments> pathsAtBounds() {
    return Stream.of(Arguments.of(2), Arguments.of(200_000));
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @MethodSource("pathsAtBounds")
  void ac5_pathsAtBounds_passChecks_reachLoad(int paths) {
    RunBacktestCommand c = command("london", 2001, 2011, 2012, ou(paths, 42L));

    LoadReached e = assertThrows(LoadReached.class, () -> service(REACHES_LOAD).run(c));

    assertEquals("load reached for london", e.getMessage());
  }

  @Test
  void ac5_fitWindow101Years_fitYearsMessage_sourceNeverRead() {
    // calendar years 1900..2000 = 101; 92 targets x 2 paths is within the budget
    RunBacktestCommand c = command("london", 1900, 1910, 2001, ou(2, 42L));

    InvalidRequestException e = invalid(MUST_NOT_READ, c);

    assertEquals(fitYearsMessage(1900, 2001, 101), e.getMessage());
    assertEquals(
        "ou fit window firstSeasonYear..lastTargetSeasonYear - 1 (1900..2000) spans 101 calendar"
            + " years; at most 100 allowed",
        e.getMessage());
  }

  @Test
  void ac5_fitWindow100Years_passesCap_reachesLoad() {
    // calendar years 1901..2000 = 100
    RunBacktestCommand c = command("london", 1901, 1911, 2001, ou(2, 42L));

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).run(c));
  }

  @Test
  void ac5_fitWindow101YearsWithoutOu_noCap_reachesLoad() {
    RunBacktestCommand c = command("london", 1900, 1910, 2001, Optional.empty());

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).run(c));
  }

  // --- AC5: order of checks -------------------------------------------------------------------

  @Test
  void ac5_rangeErrorAndMissingSeed_rangeMessageFirst() {
    RunBacktestCommand c =
        command("london", 2001, 2012, 2011, ou(OptionalInt.of(1), OptionalLong.empty()));

    assertEquals(
        "firstTargetSeasonYear 2012 is after lastTargetSeasonYear 2011",
        invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac5_missingSeedAndPathsOutOfRange_seedMessageFirst() {
    RunBacktestCommand c =
        command("london", 2001, 2011, 2012, ou(OptionalInt.of(1), OptionalLong.empty()));

    assertEquals(MISSING_SEED, invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac5_pathsOutOfRangeAndOverBudget_pathsMessageFirst() {
    // 200001 * 26 is far over the budget too
    RunBacktestCommand c = command("london", 2001, 2011, 2036, ou(200_001, 42L));

    assertEquals(pathsMessage(200_001), invalid(MUST_NOT_READ, c).getMessage());
  }

  @Test
  void ac5_overBudgetAndFitWindowOver100Years_budgetMessageFirst() {
    // 26 targets x 20000; fit window 1890..1999 = 110 calendar years
    RunBacktestCommand c = command("london", 1890, 1975, 2000, ou(20_000, 42L));

    assertEquals(budgetMessage(20_000, 26, 1975, 2000), invalid(MUST_NOT_READ, c).getMessage());
  }

  static Stream<Arguments> invalidForParis() {
    return Stream.of(
        Arguments.of(
            "first target after last",
            command("paris", 2001, 2012, 2011, Optional.empty()),
            "firstTargetSeasonYear 2012 is after lastTargetSeasonYear 2011"),
        Arguments.of(
            "seed missing",
            command("paris", 2001, 2011, 2012, ou(OptionalInt.of(10), OptionalLong.empty())),
            MISSING_SEED),
        Arguments.of("paths 1", command("paris", 2001, 2011, 2012, ou(1, 42L)), pathsMessage(1)),
        Arguments.of(
            "over budget",
            command("paris", 2001, 2011, 2036, ou(20_000, 42L)),
            budgetMessage(20_000, 26, 2011, 2036)),
        Arguments.of(
            "fit window 101 years",
            command("paris", 1900, 1910, 2001, ou(2, 42L)),
            fitYearsMessage(1900, 2001, 101)));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("invalidForParis")
  void ac5_invalidCommandForUnconfiguredCity_400MessageBeforeCurrency_sourceNeverRead(
      String label, RunBacktestCommand c, String expected) {
    assertEquals(expected, invalid(MUST_NOT_READ, c).getMessage(), label);
  }

  // --- AC6: errors at and after the load ------------------------------------------------------

  @Test
  void ac6_unconfiguredCity_cityNotFoundSameTextAsPrice_sourceNeverRead() {
    RunBacktestCommand c = command("paris", 2001, 2011, 2012, ou(100, 42L));

    CityNotFoundException e =
        assertThrows(CityNotFoundException.class, () -> service(MUST_NOT_READ).run(c));

    assertEquals(
        "no settlement currency configured for city: paris; configured cities: london",
        e.getMessage());
  }

  @Test
  void ac6_targetSeasonMissingDay_temperatureDataExceptionUnwrapped_namesSeasonAndDate() {
    DailyTemps gappy =
        DailyTemps.of(
            BacktestFixtures.without(BacktestFixtures.defaultDays(), LocalDate.of(2003, 1, 15)));
    RunBacktestCommand c = command("london", 1991, 2001, 2005, Optional.empty());

    TemperatureDataException e =
        assertThrows(TemperatureDataException.class, () -> service(city -> gappy).run(c));

    assertEquals(TemperatureDataException.class, e.getClass());
    assertTrue(e.getMessage().contains("season 2003"), e.getMessage());
    assertTrue(e.getMessage().contains("2003-01-15"), e.getMessage());
  }

  // --- AC7: reproducible ----------------------------------------------------------------------

  @Test
  void ac7_sameCommandTwice_equalResults() {
    DailyTemps temps = BacktestFixtures.defaultTemps();
    RunBacktestService s = service(city -> temps);
    RunBacktestCommand c = command("london", 1991, 2001, 2003, ou(300, 11L));

    RunBacktestResult first = s.run(c);
    RunBacktestResult second = s.run(c);

    assertEquals(first, second);
    BacktestResult b = first.backtest();
    assertEquals(3, b.targets().size());
  }

  // --- Nulls ----------------------------------------------------------------------------------

  @Test
  void nullSource_nullPointerNamingSource() {
    NullPointerException e =
        assertThrows(NullPointerException.class, () -> new RunBacktestService(null, LONDON_GBP));
    assertEquals("source", e.getMessage());
  }

  @Test
  void nullCurrencyMap_nullPointerNamingIt() {
    NullPointerException e =
        assertThrows(NullPointerException.class, () -> new RunBacktestService(REACHES_LOAD, null));
    assertEquals("settlementCurrencyByCity", e.getMessage());
  }

  @Test
  void nullCommand_nullPointerNamingCommand() {
    NullPointerException e =
        assertThrows(NullPointerException.class, () -> service(MUST_NOT_READ).run(null));
    assertEquals("command", e.getMessage());
  }
}
