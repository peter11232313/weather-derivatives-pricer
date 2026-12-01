package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Validation of the spec 008 value types: {@link OuSettings}, {@link Forecast}, {@link
 * TargetOutcome}.
 */
class BacktestValuesTest {

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  // --- OuSettings (AC8: OU paths outside 2..1,000,000) ---

  @ParameterizedTest(name = "[{index}] paths {0}")
  @ValueSource(ints = {Integer.MIN_VALUE, 0, 1, 1_000_001})
  void ac8_ouPathsOutside2To1000000_illegalArgumentNamingPathsAndValue(int paths) {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> new OuSettings(paths, 42L));
    assertMessageContains(e, "paths");
    assertMessageContains(e, String.valueOf(paths));
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @ValueSource(ints = {2, 20_000, 1_000_000})
  void ac8_ouPathsAtBounds_accepted(int paths) {
    assertEquals(paths, new OuSettings(paths, -5L).paths());
  }

  @Test
  void ouSettingsConstants_matchSpec() {
    assertEquals(20_000, OuSettings.DEFAULT_PATHS);
    assertEquals(2, OuSettings.MIN_PATHS);
    assertEquals(OuSimulation.MAX_PATHS, OuSettings.MAX_PATHS);
    assertEquals(1_000_000, OuSettings.MAX_PATHS);
  }

  @Test
  void ouSettingsWithDefaultPaths_20000PathsAndGivenSeed() {
    assertEquals(new OuSettings(20_000, 7L), OuSettings.withDefaultPaths(7L));
  }

  // --- Forecast ---

  private static Forecast forecast(double[] v, boolean inside) {
    return new Forecast(v[0], v[1], v[2], v[3], v[4], v[5], inside);
  }

  private static final String[] FIELDS = {
    "expectedPayoffGbp",
    "meanIndexHddDegC",
    "sdIndexHddDegC",
    "indexQ05HddDegC",
    "indexQ95HddDegC",
    "crpsHddDegC"
  };

  private static double[] valid() {
    return new double[] {65.0, 450.0, 40.0, 380.0, 520.0, 22.5};
  }

  static Stream<Arguments> nonFinite() {
    Stream.Builder<Arguments> cases = Stream.builder();
    for (int i = 0; i < FIELDS.length; i++) {
      for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY}) {
        cases.add(Arguments.of(FIELDS[i], i, bad));
      }
    }
    // Negative infinity on the q05 side keeps q05 <= q95, so only finiteness can reject it.
    cases.add(Arguments.of("indexQ05HddDegC", 3, Double.NEGATIVE_INFINITY));
    return cases.build();
  }

  @ParameterizedTest(name = "[{index}] {0} = {2}")
  @MethodSource("nonFinite")
  void forecastNonFinite_illegalArgumentNamingField(String field, int position, double bad) {
    double[] v = valid();
    v[position] = bad;
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> forecast(v, true));
    assertMessageContains(e, field);
  }

  static Stream<Arguments> outOfRange() {
    return Stream.of(
        Arguments.of("negative sd", 2, -0.5, "sdIndexHddDegC", "-0.5"),
        Arguments.of("negative CRPS", 5, -1.0, "crpsHddDegC", "-1.0"),
        Arguments.of("q05 above q95", 3, 521.0, "indexQ05HddDegC", "521.0"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("outOfRange")
  void forecastOutOfRange_illegalArgumentNamingFieldAndValue(
      String label, int position, double bad, String field, String value) {
    double[] v = valid();
    v[position] = bad;
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> forecast(v, true));
    assertMessageContains(e, field);
    assertMessageContains(e, value);
  }

  @Test
  void forecastEdgeValues_accepted() {
    // Swap payoffs can be negative; a degenerate forecast has sd 0, CRPS 0 and q05 = q95.
    Forecast f = new Forecast(-120.0, 450.0, 0.0, 450.0, 450.0, 0.0, true);
    assertEquals(-120.0, f.expectedPayoffGbp());
  }

  // --- TargetOutcome ---

  @Test
  void targetOutcome_forecastsCopiedUnmodifiableInMethodOrder() {
    Map<Method, Forecast> input = new EnumMap<>(Method.class);
    Forecast f = forecast(valid(), true);
    input.put(Method.DETRENDED_NORMAL, f);
    input.put(Method.BURN, f);
    TargetOutcome t = new TargetOutcome(2003, 470.0, 1_400.0, input);

    input.put(Method.OU, f);

    assertEquals(
        List.of(Method.BURN, Method.DETRENDED_NORMAL), List.copyOf(t.forecasts().keySet()));
    assertEquals(Optional.empty(), t.forecast(Method.OU));
    assertEquals(Optional.of(f), t.forecast(Method.BURN));
    assertThrows(UnsupportedOperationException.class, () -> t.forecasts().put(Method.OU, f));
  }

  @Test
  void targetOutcome_nullForecastValue_nullPointerNamingMethod() {
    Map<Method, Forecast> input = new EnumMap<>(Method.class);
    input.put(Method.BURN, null);
    NullPointerException e =
        assertThrows(NullPointerException.class, () -> new TargetOutcome(2003, 470.0, 0.0, input));
    assertMessageContains(e, "BURN");
  }

  private static MethodSummary summary(int targetCount, int insideCount) {
    return new MethodSummary(
        targetCount,
        0.0,
        OptionalDouble.empty(),
        0.0,
        0.0,
        OptionalDouble.empty(),
        insideCount,
        0.0,
        0.0,
        OptionalDouble.empty());
  }

  static Stream<Arguments> badCounts() {
    return Stream.of(
        Arguments.of(0, 0, "targetCount", "0"),
        Arguments.of(2, -1, "insideCount", "-1"),
        Arguments.of(2, 3, "insideCount", "3"));
  }

  @ParameterizedTest(name = "[{index}] targets {0}, inside {1}")
  @MethodSource("badCounts")
  void methodSummaryBadCounts_illegalArgumentNamingFieldAndValue(
      int targetCount, int insideCount, String field, String value) {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> summary(targetCount, insideCount));
    assertMessageContains(e, field);
    assertMessageContains(e, value);
  }

  @Test
  void methodSummaryCountsAtBounds_accepted() {
    assertEquals(1.0, summary(2, 2).coverage90(), 0.0);
    assertEquals(0.0, summary(1, 0).coverage90(), 0.0);
  }

  @Test
  void targetOutcome_nullForecasts_nullPointerNamingForecasts() {
    NullPointerException e =
        assertThrows(NullPointerException.class, () -> new TargetOutcome(2003, 470.0, 0.0, null));
    assertMessageContains(e, "forecasts");
  }

  @Test
  void targetOutcome_errorsArePredictedMinusRealised() {
    Map<Method, Forecast> input = new EnumMap<>(Method.class);
    input.put(Method.NORMAL, new Forecast(65.0, 450.0, 40.0, 380.0, 520.0, 22.5, false));
    TargetOutcome t = new TargetOutcome(2003, 470.0, 1_400.0, input);

    assertEquals(65.0 - 1_400.0, t.payoffErrorGbp(Method.NORMAL), 0.0);
    assertEquals(450.0 - 470.0, t.indexErrorHddDegC(Method.NORMAL), 0.0);
  }
}
