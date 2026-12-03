package com.weatherderivatives.pricer.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.application.port.in.PriceContractCommand;
import com.weatherderivatives.pricer.application.port.in.PriceContractCommand.OuOptions;
import com.weatherderivatives.pricer.application.port.in.PriceContractResult;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitWindow;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuVarianceRatio;
import com.weatherderivatives.pricer.domain.pricing.OuYearlyEffect;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Spec 009b AC5 (order of checks, today's messages) and AC8 (the core runs without Spring): {@link
 * PriceContractService} called directly with hand-written {@link TemperatureSource} fakes. Every
 * expected message is copied from {@code PriceService} as it was before 009b.
 */
class PriceContractServiceTest {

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

  private static PriceContractService service(TemperatureSource source) {
    return new PriceContractService(source, LONDON_GBP);
  }

  private static PriceContractCommand command(
      String city, int first, int last, OptionalInt target, Optional<OuOptions> ou) {
    return new PriceContractCommand(city, BacktestFixtures.januaryCall(), first, last, target, ou);
  }

  private static Optional<OuOptions> ou(OptionalInt paths, OptionalLong seed) {
    return Optional.of(new OuOptions(paths, seed));
  }

  private static Optional<OuOptions> validOu() {
    return ou(OptionalInt.of(10), OptionalLong.of(42L));
  }

  /** Today's {@code PriceService.rejectLookAhead} text. */
  private static String lookAheadMessage(int target, int first, int last) {
    return "targetSeasonYear "
        + target
        + " is inside the season window firstSeasonYear..lastSeasonYear ("
        + first
        + ".."
        + last
        + "): look-ahead (the priced season would feed its own price); for a walk-forward"
        + " back-test use a year after "
        + last
        + " (e.g. "
        + (last + 1L)
        + "); a year before "
        + first
        + " is allowed but is a hindcast fitted on later seasons";
  }

  private static final String OU_WITHOUT_TARGET =
      "ou requires targetSeasonYear: the OU simulation prices a target season";
  private static final String MISSING_SEED = "missing required field: ou.seed";

  private static String pathsMessage(int paths) {
    return "ou.paths must be between 2 and 200000, got "
        + paths
        + " (one path has no standard error)";
  }

  // --- AC5: order of checks ---------------------------------------------------------------------

  @Test
  void ac5_lookAheadAndMissingSeed_lookAheadMessage_sourceNeverRead() {
    PriceContractCommand c =
        command(
            "london",
            2001,
            2010,
            OptionalInt.of(2005),
            ou(OptionalInt.of(10), OptionalLong.empty()));

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(lookAheadMessage(2005, 2001, 2010), e.getMessage());
  }

  @Test
  void ac5_ouWithoutTargetAndMissingSeed_targetMessage_sourceNeverRead() {
    PriceContractCommand c =
        command(
            "london",
            2001,
            2010,
            OptionalInt.empty(),
            ou(OptionalInt.of(10), OptionalLong.empty()));

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(OU_WITHOUT_TARGET, e.getMessage());
  }

  @Test
  void ac5_missingSeedAndPathsOutOfRange_seedMessage_sourceNeverRead() {
    PriceContractCommand c =
        command(
            "london",
            2001,
            2010,
            OptionalInt.of(2011),
            ou(OptionalInt.of(1), OptionalLong.empty()));

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(MISSING_SEED, e.getMessage());
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @MethodSource("pathsOutOfRange")
  void ac5_pathsOutOfRangeAnd101YearWindow_pathsMessage_sourceNeverRead(int paths) {
    PriceContractCommand c =
        command(
            "london",
            1900,
            2000,
            OptionalInt.of(2001),
            ou(OptionalInt.of(paths), OptionalLong.of(42L)));

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(pathsMessage(paths), e.getMessage());
  }

  static Stream<Arguments> pathsOutOfRange() {
    return Stream.of(Arguments.of(0), Arguments.of(1), Arguments.of(200_001));
  }

  @Test
  void ac5_validOuWith101YearWindow_fitYearsMessageNamingBothYears_sourceNeverRead() {
    PriceContractCommand c = command("london", 1900, 2000, OptionalInt.of(2001), validOu());

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(
        "ou fit window firstSeasonYear..lastSeasonYear (1900..2000) spans 101 calendar years;"
            + " at most 100 allowed",
        e.getMessage());
  }

  @Test
  void ac5_windowSpanOverflowingInt_fitYearsMessageInLong_sourceNeverRead() {
    // last - first + 1 overflows int; today's service counts the years in long
    PriceContractCommand c =
        command(
            "london",
            Integer.MIN_VALUE + 1,
            Integer.MAX_VALUE - 1,
            OptionalInt.of(Integer.MAX_VALUE),
            validOu());

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(
        "ou fit window firstSeasonYear..lastSeasonYear (-2147483647..2147483646) spans"
            + " 4294967294 calendar years; at most 100 allowed",
        e.getMessage());
  }

  static Stream<Arguments> invalidOuForParis() {
    return Stream.of(
        Arguments.of(
            "no target",
            OptionalInt.empty(),
            ou(OptionalInt.of(10), OptionalLong.of(42L)),
            OU_WITHOUT_TARGET),
        Arguments.of(
            "seed missing",
            OptionalInt.of(2011),
            ou(OptionalInt.of(10), OptionalLong.empty()),
            MISSING_SEED),
        Arguments.of(
            "paths 1",
            OptionalInt.of(2011),
            ou(OptionalInt.of(1), OptionalLong.of(42L)),
            pathsMessage(1)),
        Arguments.of(
            "paths 200,001",
            OptionalInt.of(2011),
            ou(OptionalInt.of(200_001), OptionalLong.of(42L)),
            pathsMessage(200_001)));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("invalidOuForParis")
  void ac5_invalidOuForUnconfiguredCity_ouErrorFirst_sourceNeverRead(
      String label, OptionalInt target, Optional<OuOptions> ou, String expected) {
    PriceContractCommand c = command("paris", 2001, 2010, target, ou);

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(expected, e.getMessage(), label);
  }

  @Test
  void ac5_unconfiguredCity_cityNotFoundNamingConfiguredCities_sourceNeverRead() {
    PriceContractCommand c = command("paris", 2001, 2005, OptionalInt.empty(), Optional.empty());

    CityNotFoundException e =
        assertThrows(CityNotFoundException.class, () -> service(MUST_NOT_READ).price(c));

    assertEquals(
        "no settlement currency configured for city: paris; configured cities: london",
        e.getMessage());
  }

  @Test
  void ac5_unconfiguredCityWithSeveralConfigured_citiesListedSorted() {
    PriceContractService s =
        new PriceContractService(MUST_NOT_READ, Map.of("oslo", "NOK", "berlin", "EUR"));
    PriceContractCommand c = command("paris", 2001, 2005, OptionalInt.empty(), Optional.empty());

    CityNotFoundException e = assertThrows(CityNotFoundException.class, () -> s.price(c));

    assertEquals(
        "no settlement currency configured for city: paris; configured cities: berlin, oslo",
        e.getMessage());
  }

  @Test
  void ac5_emptyCurrencyMap_cityNotFoundNamingNone_sourceNeverRead() {
    PriceContractService s = new PriceContractService(MUST_NOT_READ, Map.of());
    PriceContractCommand c = command("london", 2001, 2005, OptionalInt.empty(), Optional.empty());

    CityNotFoundException e = assertThrows(CityNotFoundException.class, () -> s.price(c));

    assertEquals(
        "no settlement currency configured for city: london; configured cities: (none)",
        e.getMessage());
  }

  @Test
  void ac5_sourceThrowsCityNotFound_sameInstancePropagates() {
    CityNotFoundException fromSource =
        new CityNotFoundException("no data for city: london", new IllegalArgumentException("x"));
    TemperatureSource source =
        city -> {
          throw fromSource;
        };
    PriceContractCommand c = command("london", 2001, 2005, OptionalInt.empty(), Optional.empty());

    CityNotFoundException e =
        assertThrows(CityNotFoundException.class, () -> service(source).price(c));

    assertSame(fromSource, e);
  }

  static Stream<Arguments> validPaths() {
    return Stream.of(
        Arguments.of(OptionalInt.of(2)),
        Arguments.of(OptionalInt.of(200_000)),
        Arguments.of(OptionalInt.empty()));
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @MethodSource("validPaths")
  void ac5_pathsAtBoundsOrDefault_passChecks_reachLoad(OptionalInt paths) {
    PriceContractCommand c =
        command("london", 2001, 2010, OptionalInt.of(2011), ou(paths, OptionalLong.of(42L)));

    LoadReached e = assertThrows(LoadReached.class, () -> service(REACHES_LOAD).price(c));

    assertEquals("load reached for london", e.getMessage());
  }

  @Test
  void ac5_window100YearsWithOu_passesCap_reachesLoad() {
    PriceContractCommand c = command("london", 1901, 2000, OptionalInt.of(2001), validOu());

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).price(c));
  }

  @Test
  void ac5_window101YearsWithoutOu_noCap_reachesLoad() {
    PriceContractCommand c = command("london", 1900, 2000, OptionalInt.of(2001), Optional.empty());

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).price(c));
  }

  @Test
  void ac5_firstAfterLastWithOu_capSkipped_reachesLoad() {
    // an empty window is not longer than 100 years; the library reports the range after the load
    PriceContractCommand c = command("london", 2010, 2001, OptionalInt.of(2011), validOu());

    assertThrows(LoadReached.class, () -> service(REACHES_LOAD).price(c));
  }

  // --- After the load: in-memory data
  // -------------------------------------------------------------

  /** January days only, of each year in {@code firstYear..lastYear}: Tmax 6 °C, Tmin 2 °C. */
  private static DailyTemps januaries(int firstYear, int lastYear) {
    List<DailyTemp> days = new ArrayList<>();
    for (int y = firstYear; y <= lastYear; y++) {
      for (int d = 1; d <= 31; d++) {
        days.add(new DailyTemp(LocalDate.of(y, 1, d), 6.0 + (y % 3), 2.0));
      }
    }
    return DailyTemps.of(days);
  }

  @Test
  void ac5_libraryArgumentErrorAfterLoad_invalidRequestKeepsCause() {
    DailyTemps temps = januaries(2001, 2010);
    PriceContractCommand c = command("london", 2010, 2001, OptionalInt.empty(), Optional.empty());

    InvalidRequestException e =
        assertThrows(InvalidRequestException.class, () -> service(city -> temps).price(c));

    IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
    assertEquals(cause.getMessage(), e.getMessage());
    assertTrue(e.getMessage().contains("2010"), e.getMessage());
  }

  @Test
  void ac5_ouFitWindowTooFewDays_temperatureDataException() {
    // 10 Januaries = 310 days in the fit window 2001-01-01..2010-12-31; OuModelFit needs 1095
    DailyTemps temps = januaries(2001, 2010);
    PriceContractCommand c = command("london", 2001, 2010, OptionalInt.of(2011), validOu());

    TemperatureDataException e =
        assertThrows(TemperatureDataException.class, () -> service(city -> temps).price(c));

    assertEquals(
        "fit window 2001-01-01..2010-12-31 has 310 days with data; at least 1095 needed",
        e.getMessage());
    assertInstanceOf(IllegalArgumentException.class, e.getCause());
  }

  // --- AC8: the core prices without Spring
  // --------------------------------------------------------

  @Test
  void ac8_noTarget_plainResultOnly_equalsLibrary() {
    DailyTemps temps = BacktestFixtures.defaultTemps();
    HddContract jan = BacktestFixtures.januaryCall();
    PriceContractCommand c = command("london", 1991, 2005, OptionalInt.empty(), Optional.empty());

    PriceContractResult r = service(city -> temps).price(c);

    assertEquals("london", r.city());
    assertEquals("GBP", r.currency());
    assertEquals(IndexDistributionAnalysis.run(jan, temps, 1991, 2005), r.plain());
    assertFalse(r.detrended().isPresent());
    assertFalse(r.ou().isPresent());
  }

  @Test
  void ac8_targetAndOu_allPartsEqualLibraryCalls() {
    DailyTemps temps = BacktestFixtures.defaultTemps();
    HddContract jan = BacktestFixtures.januaryCall();
    PriceContractCommand c =
        command(
            "london",
            1991,
            2005,
            OptionalInt.of(2006),
            ou(OptionalInt.of(1_000), OptionalLong.of(42L)));

    PriceContractResult r = service(city -> temps).price(c);

    IndexDistributionResult normal =
        IndexDistributionAnalysis.runDetrended(jan, temps, 1991, 2005, 2006);
    assertEquals(IndexDistributionAnalysis.run(jan, temps, 1991, 2005), r.plain());
    PriceContractResult.Detrended detrended = r.detrended().orElseThrow();
    assertEquals(DetrendedBurnAnalysis.run(jan, temps, 1991, 2005, 2006), detrended.burn());
    assertEquals(normal, detrended.normal());

    PriceContractResult.Ou ou = r.ou().orElseThrow();
    OuModel model = OuModelFit.fit(temps, LocalDate.of(1991, 1, 1), LocalDate.of(2005, 12, 31));
    OuYearlyEffect effect =
        OuYearlyEffect.estimate(
            model,
            temps,
            new OuFitWindow(LocalDate.of(1991, 1, 1), LocalDate.of(2005, 12, 31)),
            jan);
    OuSimulationResult sim = OuSimulation.price(model, jan, 2006, 1_000, 42L, effect);
    assertEquals(model, ou.model());
    assertEquals(effect, ou.yearlyEffect());
    assertEquals(sim, ou.simulation());
    Double ratio = OuVarianceRatio.ratio(sim.sdIndexHddDegC(), normal.sdIndexHddDegC());
    assertEquals(OptionalDouble.of(ratio), ou.varianceRatio());
    assertEquals(OuVarianceRatio.withinBand(ratio), ou.varianceRatioWithinBand());
  }

  @Test
  void ac8_targetWithoutOu_detrendedPresent_ouEmpty() {
    DailyTemps temps = BacktestFixtures.defaultTemps();
    PriceContractCommand c = command("london", 1991, 2005, OptionalInt.of(2006), Optional.empty());

    PriceContractResult r = service(city -> temps).price(c);

    assertEquals(2006, r.detrended().orElseThrow().burn().targetSeasonYear());
    assertFalse(r.ou().isPresent());
  }

  @Test
  void ac3_hindcastSeasonEndingInsideWindow_ouFitStartsAfterTargetAccrual() {
    // Nov-Mar season 1990 = Nov 1990..Mar 1991; its accrual ends 1991-03-31 inside 1991..2004,
    // so the fit window is 1991-04-01..2004-12-31 (spec 009b AC2), not 1991-01-01..
    DailyTemps temps = BacktestFixtures.defaultTemps();
    PriceContractCommand c =
        new PriceContractCommand(
            "london",
            BacktestFixtures.novMarCall(),
            1991,
            2004,
            OptionalInt.of(1990),
            ou(OptionalInt.of(100), OptionalLong.of(42L)));

    PriceContractResult r = service(city -> temps).price(c);

    OuModel model = r.ou().orElseThrow().model();
    assertEquals(LocalDate.of(1991, 4, 1), model.seasonal().firstDay());
    assertEquals(LocalDate.of(2004, 12, 31), model.lastDay());
  }
}
