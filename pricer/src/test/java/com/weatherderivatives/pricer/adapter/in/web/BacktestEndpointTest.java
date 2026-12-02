package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertError;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertOk;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.body;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.num;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.postBacktest;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.writeCity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import com.weatherderivatives.pricer.domain.backtest.Forecast;
import com.weatherderivatives.pricer.domain.backtest.Method;
import com.weatherderivatives.pricer.domain.backtest.MethodSummary;
import com.weatherderivatives.pricer.domain.backtest.OuSettings;
import com.weatherderivatives.pricer.domain.backtest.TargetOutcome;
import com.weatherderivatives.pricer.domain.backtest.WalkForwardBacktest;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/**
 * Spec 006 amendment E through {@code POST /backtest}: parity with {@link WalkForwardBacktest#run}
 * on the same days (compared exactly), the response shape, single-target nulls, the OU default and
 * budget, and reproducibility.
 *
 * <p>Fixture cities: {@code sim}, simulated days 2001-01-01..2030-12-31 ({@link
 * BacktestFixtures#simulatedDays}); {@code long}, simulated days 1981-01-01..2015-12-31, for the 25
 * target budget case (25 targets plus 10 training seasons do not fit in {@code sim}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class BacktestEndpointTest {

  private static final List<String> TOP_LEVEL_FIELDS =
      List.of(
          "city",
          "currency",
          "firstSeasonYear",
          "firstTargetSeasonYear",
          "lastTargetSeasonYear",
          "ou",
          "summaries",
          "targets");

  private static final List<String> OU_FIELDS = List.of("paths", "seed");

  private static final List<String> SUMMARY_FIELDS =
      List.of(
          "method",
          "targetCount",
          "payoffBiasGbp",
          "payoffBiasStdErrorGbp",
          "payoffRmseGbp",
          "indexBiasHddDegC",
          "indexBiasStdErrorHddDegC",
          "insideCount",
          "coverage90",
          "meanCrpsHddDegC",
          "pairedCrpsDiffHddDegC",
          "pairedCrpsDiffStdErrorHddDegC");

  private static final List<String> STD_ERROR_FIELDS =
      List.of("payoffBiasStdErrorGbp", "indexBiasStdErrorHddDegC", "pairedCrpsDiffStdErrorHddDegC");

  private static final List<String> TARGET_FIELDS =
      List.of("seasonYear", "realisedIndexHddDegC", "realisedPayoffGbp", "forecasts");

  private static final List<String> FORECAST_FIELDS =
      List.of(
          "method",
          "expectedPayoffGbp",
          "meanIndexHddDegC",
          "sdIndexHddDegC",
          "indexQ05HddDegC",
          "indexQ95HddDegC",
          "crpsHddDegC",
          "inside90");

  private static final List<String> FOUR_METHODS =
      List.of("BURN", "NORMAL", "DETRENDED_BURN", "DETRENDED_NORMAL");

  private static final List<String> FIVE_METHODS =
      List.of("BURN", "NORMAL", "DETRENDED_BURN", "DETRENDED_NORMAL", "OU");

  private static final HddContract JAN = BacktestFixtures.januaryCall();

  @TempDir static Path root;

  @Autowired MockMvc mvc;

  private static Path dataDir() {
    return root.resolve("pricer-data");
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("pricer.data-dir", () -> dataDir().toString());
    for (String city : List.of("sim", "long")) {
      registry.add("pricer.settlement-currency." + city, () -> "GBP");
    }
  }

  static List<DailyTemp> simDays() {
    return BacktestFixtures.simulatedDays(
        LocalDate.of(2001, 1, 1), LocalDate.of(2030, 12, 31), BacktestFixtures.DATA_SEED);
  }

  private static List<DailyTemp> longDays() {
    return BacktestFixtures.simulatedDays(
        LocalDate.of(1981, 1, 1), LocalDate.of(2015, 12, 31), BacktestFixtures.DATA_SEED);
  }

  @BeforeAll
  static void writeFiles() throws Exception {
    Files.createDirectories(dataDir());
    writeCity(dataDir(), "sim", simDays());
    writeCity(dataDir(), "long", longDays());
  }

  /** Jan call K 400, tick 20, base 18 (the default), as {@link BacktestFixtures#januaryCall()}. */
  static Map<String, Object> request(
      String city, int first, int firstTarget, int lastTarget, Object ou) {
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("city", city);
    req.put("type", "CALL");
    req.put("firstMonth", "2001-01");
    req.put("lastMonth", "2001-01");
    req.put("strikeHddDegC", 400.0);
    req.put("tickGbpPerDegC", 20.0);
    req.put("capGbp", null);
    req.put("dailyHddDecimals", null);
    req.put("baseC", null);
    req.put("firstSeasonYear", first);
    req.put("firstTargetSeasonYear", firstTarget);
    req.put("lastTargetSeasonYear", lastTarget);
    req.put("ou", ou);
    return req;
  }

  static Map<String, Object> ou(Integer paths, Long seed) {
    Map<String, Object> ou = new LinkedHashMap<>();
    if (paths != null) {
      ou.put("paths", paths);
    }
    if (seed != null) {
      ou.put("seed", seed);
    }
    return ou;
  }

  private static List<String> names(JsonNode node) {
    return new ArrayList<>(node.propertyNames());
  }

  private static List<String> methods(JsonNode array) {
    List<String> out = new ArrayList<>();
    for (JsonNode n : array) {
      out.add(n.get("method").asString());
    }
    return out;
  }

  private static void assertIntegral(long expected, JsonNode node, String field) {
    JsonNode value = node.get(field);
    assertNotNull(value, () -> "missing field " + field + " in " + node);
    assertTrue(value.isIntegralNumber(), () -> field + " is not an integer in " + node);
    assertEquals(expected, value.asLong(), field);
  }

  private static void assertNullableNumber(OptionalDouble expected, JsonNode node, String field) {
    JsonNode value = node.get(field);
    assertNotNull(value, () -> "missing field " + field + " in " + node);
    if (expected.isPresent()) {
      assertEquals(expected.getAsDouble(), num(node, field), field);
    } else {
      assertTrue(value.isNull(), () -> field + " should be null in " + node);
    }
  }

  /** Asserts the whole response equals the library result, field by field, exactly. */
  private static void assertParity(BacktestResult expected, JsonNode r) {
    assertEquals("sim", r.get("city").asString());
    assertEquals("GBP", r.get("currency").asString());
    assertIntegral(expected.firstSeasonYear(), r, "firstSeasonYear");
    assertIntegral(expected.firstTargetSeasonYear(), r, "firstTargetSeasonYear");
    assertIntegral(expected.lastTargetSeasonYear(), r, "lastTargetSeasonYear");
    if (expected.ou().isPresent()) {
      assertIntegral(expected.ou().get().paths(), r.get("ou"), "paths");
      assertIntegral(expected.ou().get().seed(), r.get("ou"), "seed");
    } else {
      assertTrue(r.get("ou").isNull(), () -> "ou should be null: " + r);
    }

    JsonNode summaries = r.get("summaries");
    List<Method> expectedMethods = new ArrayList<>(expected.summaries().keySet());
    assertEquals(expectedMethods.stream().map(Method::name).toList(), methods(summaries));
    for (int k = 0; k < expectedMethods.size(); k++) {
      Method m = expectedMethods.get(k);
      MethodSummary e = expected.summaries().get(m);
      JsonNode s = summaries.get(k);
      String at = m + ".";
      assertIntegral(e.targetCount(), s, "targetCount");
      assertEquals(e.payoffBiasGbp(), num(s, "payoffBiasGbp"), at + "payoffBiasGbp");
      assertNullableNumber(e.payoffBiasStdErrorGbp(), s, "payoffBiasStdErrorGbp");
      assertEquals(e.payoffRmseGbp(), num(s, "payoffRmseGbp"), at + "payoffRmseGbp");
      assertEquals(e.indexBiasHddDegC(), num(s, "indexBiasHddDegC"), at + "indexBiasHddDegC");
      assertNullableNumber(e.indexBiasStdErrorHddDegC(), s, "indexBiasStdErrorHddDegC");
      assertIntegral(e.insideCount(), s, "insideCount");
      assertEquals(e.coverage90(), num(s, "coverage90"), at + "coverage90");
      assertEquals(e.meanCrpsHddDegC(), num(s, "meanCrpsHddDegC"), at + "meanCrpsHddDegC");
      assertEquals(
          e.pairedCrpsDiffHddDegC(), num(s, "pairedCrpsDiffHddDegC"), at + "pairedCrpsDiff");
      assertNullableNumber(e.pairedCrpsDiffStdErrorHddDegC(), s, "pairedCrpsDiffStdErrorHddDegC");
    }

    JsonNode targets = r.get("targets");
    assertEquals(expected.targets().size(), targets.size(), () -> "targets: " + targets);
    for (int i = 0; i < expected.targets().size(); i++) {
      TargetOutcome e = expected.targets().get(i);
      JsonNode t = targets.get(i);
      assertIntegral(e.seasonYear(), t, "seasonYear");
      assertEquals(e.realisedIndexHddDegC(), num(t, "realisedIndexHddDegC"), "realised index");
      assertEquals(e.realisedPayoffGbp(), num(t, "realisedPayoffGbp"), "realised payoff");
      JsonNode forecasts = t.get("forecasts");
      List<Method> fm = new ArrayList<>(e.forecasts().keySet());
      assertEquals(fm.stream().map(Method::name).toList(), methods(forecasts));
      for (int k = 0; k < fm.size(); k++) {
        Forecast f = e.forecasts().get(fm.get(k));
        JsonNode j = forecasts.get(k);
        String at = e.seasonYear() + " " + fm.get(k) + ".";
        assertEquals(f.expectedPayoffGbp(), num(j, "expectedPayoffGbp"), at + "expectedPayoff");
        assertEquals(f.meanIndexHddDegC(), num(j, "meanIndexHddDegC"), at + "meanIndex");
        assertEquals(f.sdIndexHddDegC(), num(j, "sdIndexHddDegC"), at + "sdIndex");
        assertEquals(f.indexQ05HddDegC(), num(j, "indexQ05HddDegC"), at + "q05");
        assertEquals(f.indexQ95HddDegC(), num(j, "indexQ95HddDegC"), at + "q95");
        assertEquals(f.crpsHddDegC(), num(j, "crpsHddDegC"), at + "crps");
        assertTrue(j.get("inside90").isBoolean(), () -> at + "inside90 not boolean: " + j);
        assertEquals(f.inside90(), j.get("inside90").asBoolean(), at + "inside90");
      }
    }
  }

  private MockHttpServletResponse send(Map<String, Object> request) throws Exception {
    return postBacktest(mvc, request);
  }

  // --- AC1: parity ----------------------------------------------------------------------------

  @Test
  void ac1_janK400Targets2011To2014WithOu_everyNumberEqualsLibraryRun() throws Exception {
    JsonNode r = assertOk(send(request("sim", 2001, 2011, 2014, ou(2000, 7L))));

    BacktestResult expected =
        WalkForwardBacktest.run(
            JAN, DailyTemps.of(simDays()), 2001, 2011, 2014, new OuSettings(2000, 7L));
    assertParity(expected, r);
    assertEquals(FIVE_METHODS, methods(r.get("summaries")));
  }

  @Test
  void ac1_withoutOu_everyNumberEqualsLibraryRun_ouAbsentEverywhere() throws Exception {
    Map<String, Object> absent = request("sim", 2001, 2011, 2014, null);
    absent.remove("ou");

    JsonNode r = assertOk(send(absent));
    JsonNode rNull = assertOk(send(request("sim", 2001, 2011, 2014, null)));

    BacktestResult expected =
        WalkForwardBacktest.run(JAN, DailyTemps.of(simDays()), 2001, 2011, 2014, null);
    assertParity(expected, r);
    assertTrue(r.get("ou").isNull(), () -> "ou should be null: " + r);
    assertEquals(FOUR_METHODS, methods(r.get("summaries")));
    for (JsonNode t : r.get("targets")) {
      assertEquals(FOUR_METHODS, methods(t.get("forecasts")), () -> "forecasts of " + t);
    }
    assertEquals(r, rNull, "absent ou and \"ou\": null must give the same response");
  }

  // --- AC2: shape -----------------------------------------------------------------------------

  @Test
  void ac2_validRequest_exactFieldsInOrderAtAllLevels_methodOrder_coverageIsInsideOverCount()
      throws Exception {
    JsonNode r = assertOk(send(request("sim", 2001, 2011, 2013, ou(500, 3L))));

    assertEquals(TOP_LEVEL_FIELDS, names(r));
    assertEquals(OU_FIELDS, names(r.get("ou")));
    assertTrue(r.get("summaries").isArray(), () -> "summaries: " + r);
    assertTrue(r.get("targets").isArray(), () -> "targets: " + r);
    assertEquals(FIVE_METHODS, methods(r.get("summaries")));
    for (JsonNode s : r.get("summaries")) {
      assertEquals(SUMMARY_FIELDS, names(s));
      double expected = (double) s.get("insideCount").asInt() / s.get("targetCount").asInt();
      assertEquals(expected, num(s, "coverage90"), () -> "coverage90 of " + s);
      assertIntegral(3, s, "targetCount");
    }
    assertEquals(3, r.get("targets").size());
    int year = 2011;
    for (JsonNode t : r.get("targets")) {
      assertEquals(TARGET_FIELDS, names(t));
      assertIntegral(year++, t, "seasonYear");
      assertEquals(FIVE_METHODS, methods(t.get("forecasts")));
      for (JsonNode f : t.get("forecasts")) {
        assertEquals(FORECAST_FIELDS, names(f));
      }
    }
  }

  // --- AC3: single target ---------------------------------------------------------------------

  @Test
  void ac3_singleTarget_everyStdErrorNull_otherFieldsNumbers() throws Exception {
    JsonNode r = assertOk(send(request("sim", 2001, 2011, 2011, ou(500, 3L))));

    assertEquals(FIVE_METHODS, methods(r.get("summaries")));
    for (JsonNode s : r.get("summaries")) {
      for (String field : SUMMARY_FIELDS) {
        JsonNode value = s.get(field);
        assertNotNull(value, () -> "missing " + field + " in " + s);
        if (STD_ERROR_FIELDS.contains(field)) {
          assertTrue(value.isNull(), () -> field + " should be null in " + s);
        } else if (field.equals("method")) {
          assertTrue(value.isString(), () -> "method: " + s);
        } else {
          assertTrue(value.isNumber(), () -> field + " should be a number in " + s);
        }
      }
      assertIntegral(1, s, "targetCount");
    }
  }

  // --- AC4: defaults and budget ---------------------------------------------------------------

  @Test
  void ac4_ouWithoutPaths_20000PathsRunAndReported() throws Exception {
    JsonNode r = assertOk(send(request("sim", 2001, 2011, 2011, ou(null, 7L))));

    assertIntegral(20_000, r.get("ou"), "paths");
    assertIntegral(7, r.get("ou"), "seed");
    BacktestResult expected =
        WalkForwardBacktest.run(
            JAN, DailyTemps.of(simDays()), 2001, 2011, 2011, new OuSettings(20_000, 7L));
    assertParity(expected, r);
  }

  @Test
  void ac4_26TargetsTimes20000Paths_400NamingPathsTargetsAndBudget() throws Exception {
    String message =
        assertError(
            send(request("sim", 2001, 2011, 2036, ou(20_000, 42L))), 400, "invalid_request");

    assertEquals(
        "ou.paths * target seasons must be at most 500000, got 20000 * 26 = 520000"
            + " (targets 2011..2036); lower ou.paths or the target range",
        message);
  }

  @Test
  void ac4_25TargetsTimes20000Paths_atBudget_runs() throws Exception {
    // one-month contract keeps 25 x 20000 paths cheap
    JsonNode r = assertOk(send(request("long", 1981, 1991, 2015, ou(20_000, 42L))));

    assertIntegral(20_000, r.get("ou"), "paths");
    assertEquals(FIVE_METHODS, methods(r.get("summaries")));
    for (JsonNode s : r.get("summaries")) {
      assertIntegral(25, s, "targetCount");
    }
    assertEquals(25, r.get("targets").size());
  }

  // --- AC7: reproducible ----------------------------------------------------------------------

  @Test
  void ac7_sameRequestTwice_identicalBodies() throws Exception {
    Map<String, Object> req = request("sim", 2001, 2011, 2013, ou(500, 3L));

    MockHttpServletResponse first = send(req);
    MockHttpServletResponse second = send(req);

    assertOk(first);
    assertEquals(body(first), body(second));
  }
}
