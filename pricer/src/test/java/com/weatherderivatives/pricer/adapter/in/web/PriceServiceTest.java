package com.weatherderivatives.pricer.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.config.PricerProperties;
import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Unit tests of the price path without Spring: web mapper, use case, web mapper ({@link
 * ApiTestSupport#price}; before spec 009b, {@code PriceService}).
 */
class PriceServiceTest {

  private static final TemperatureSource NO_DATA =
      city -> {
        throw new AssertionError("the source must not be read for an invalid contract");
      };

  /** The default configuration's currency map (spec 006 amendment C); the data folder is unused. */
  private static final PricerProperties LONDON_GBP =
      new PricerProperties(Path.of("unused"), Map.of("london", "GBP"));

  @Test
  void invalidContractTerm_invalidRequestKeepsLibraryCause() {
    PriceRequest negativeStrike =
        new PriceRequest(
            "london",
            ContractType.CALL,
            YearMonth.of(2001, 1),
            YearMonth.of(2001, 1),
            -1.0,
            20.0,
            null,
            null,
            null,
            2001,
            2010,
            null,
            null);

    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class,
            () -> ApiTestSupport.price(NO_DATA, LONDON_GBP, negativeStrike));

    IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
    assertEquals(cause.getMessage(), e.getMessage());
    assertTrue(e.getMessage().contains("strike"), e.getMessage());
  }

  @Test
  void amendmentC_cityNotInCurrencyMap_cityNotFoundNamingCities_sourceNeverRead() {
    TemperatureSource mustNotRead =
        city -> {
          throw new AssertionError("the source must not be read for an unconfigured city: " + city);
        };
    PriceRequest paris =
        new PriceRequest(
            "paris",
            ContractType.CALL,
            YearMonth.of(2001, 1),
            YearMonth.of(2001, 1),
            400.0,
            20.0,
            null,
            null,
            null,
            2001,
            2005,
            null,
            null);

    CityNotFoundException e =
        assertThrows(
            CityNotFoundException.class,
            () -> ApiTestSupport.price(mustNotRead, LONDON_GBP, paris));

    assertTrue(e.getMessage().contains("paris"), e.getMessage());
    assertTrue(e.getMessage().contains("london"), e.getMessage());
  }

  // ---------------------------------------------------------------------------------------------
  // Amendment D: OU request checks run after the look-ahead guard, before the currency check and
  // the load
  // ---------------------------------------------------------------------------------------------

  /** Thrown by {@link #REACHES_LOAD}: the request passed every check that runs before the load. */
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

  /** January call K 400, tick 20, with the given season window, target and {@code ou}. */
  private static PriceRequest ouRequest(
      String city, int first, int last, Integer target, OuRequest ou) {
    return new PriceRequest(
        city,
        ContractType.CALL,
        YearMonth.of(2001, 1),
        YearMonth.of(2001, 1),
        400.0,
        20.0,
        null,
        null,
        null,
        first,
        last,
        target,
        ou);
  }

  static Stream<Arguments> invalidOu() {
    return Stream.of(
        Arguments.of("seed null", 2011, new OuRequest(10, null), "ou.seed"),
        Arguments.of("paths 0", 2011, new OuRequest(0, 42L), "paths"),
        Arguments.of("paths 1", 2011, new OuRequest(1, 42L), "paths"),
        Arguments.of("paths 200,001", 2011, new OuRequest(200_001, 42L), "paths"),
        Arguments.of("no targetSeasonYear", null, new OuRequest(10, 42L), "targetSeasonYear"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("invalidOu")
  void amendmentD_ac5_invalidOuForUnconfiguredCity_invalidRequestNamingField_sourceNeverRead(
      String label, Integer target, OuRequest ou, String field) {
    PriceRequest paris = ouRequest("paris", 2001, 2010, target, ou);

    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class, () -> ApiTestSupport.price(NO_DATA, LONDON_GBP, paris));

    assertTrue(e.getMessage().contains(field), e.getMessage());
  }

  static Stream<Arguments> validPaths() {
    return Stream.of(Arguments.of(2), Arguments.of(200_000), Arguments.of((Integer) null));
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @MethodSource("validPaths")
  void amendmentD_ac6_pathsAtBoundsOrDefault_passChecks_reachLoad(Integer paths) {
    PriceRequest london = ouRequest("london", 2001, 2010, 2011, new OuRequest(paths, 42L));

    assertThrows(LoadReached.class, () -> ApiTestSupport.price(REACHES_LOAD, LONDON_GBP, london));
  }

  @Test
  void amendmentD_ac6_defaultsAreSpecValues() {
    assertEquals(100_000, OuRequest.DEFAULT_PATHS);
    assertEquals(200_000, OuRequest.MAX_API_PATHS);
  }

  @Test
  void amendmentD_ac9_window101YearsWithOu_invalidRequestNamingBothYears_sourceNeverRead() {
    PriceRequest window = ouRequest("london", 1900, 2000, 2001, new OuRequest(10, 42L));

    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class, () -> ApiTestSupport.price(NO_DATA, LONDON_GBP, window));

    assertTrue(e.getMessage().contains("firstSeasonYear"), e.getMessage());
    assertTrue(e.getMessage().contains("lastSeasonYear"), e.getMessage());
  }

  @Test
  void amendmentD_ac9_windowSpanOverflowingInt_invalidRequestNamingBothYears() {
    // last - first + 1 overflows int; the window is still far longer than 100 years
    PriceRequest window =
        ouRequest(
            "london",
            Integer.MIN_VALUE + 1,
            Integer.MAX_VALUE - 1,
            Integer.MAX_VALUE,
            new OuRequest(10, 42L));

    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class, () -> ApiTestSupport.price(NO_DATA, LONDON_GBP, window));

    assertTrue(e.getMessage().contains("firstSeasonYear"), e.getMessage());
    assertTrue(e.getMessage().contains("lastSeasonYear"), e.getMessage());
  }

  @Test
  void amendmentD_ac9_window100YearsWithOu_passesCap_reachesLoad() {
    PriceRequest window = ouRequest("london", 1901, 2000, 2001, new OuRequest(10, 42L));

    assertThrows(LoadReached.class, () -> ApiTestSupport.price(REACHES_LOAD, LONDON_GBP, window));
  }

  @Test
  void amendmentD_ac9_window101YearsWithoutOu_noCap_reachesLoad() {
    PriceRequest window = ouRequest("london", 1900, 2000, 2001, null);

    assertThrows(LoadReached.class, () -> ApiTestSupport.price(REACHES_LOAD, LONDON_GBP, window));
  }

  @Test
  void amendmentD_ac9_firstAfterLastWithOu_capSkipped_reachesLoad() {
    // an empty window is not longer than 100 years; the library reports the range after the load
    PriceRequest window = ouRequest("london", 2010, 2001, 2011, new OuRequest(10, 42L));

    assertThrows(LoadReached.class, () -> ApiTestSupport.price(REACHES_LOAD, LONDON_GBP, window));
  }
}
