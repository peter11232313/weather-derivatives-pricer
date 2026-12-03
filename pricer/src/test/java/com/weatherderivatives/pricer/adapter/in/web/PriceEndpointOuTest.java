package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.addConstant;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertBurn;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertContains;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertError;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertMentionsNumber;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertNormal;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertOk;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.fieldNames;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.num;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.postPrice;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.workedExampleRequest;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.writeCity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.index.HddIndex;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnResult;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitWindow;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuVarianceRatio;
import com.weatherderivatives.pricer.domain.pricing.OuYearlyEffect;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec 006 amendment D through {@code POST /price}: the optional {@code ou} request object and the
 * daily OU simulation price in the response. Expected values are hand-computed (the noise-free
 * {@code flat12} file) or the library's own {@link OuModelFit#fit}, {@link OuYearlyEffect#estimate}
 * (spec 007 amendment A) and {@link OuSimulation#price} with that effect on the same {@link
 * DailyTemps}, compared exactly.
 *
 * <p>Fixture cities: {@code flat12}, {@code nojuly}, {@code trend}, {@code winter} have files;
 * {@code nofile} is configured but has no file; {@code paris} is not configured at all.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PriceEndpointOuTest {

  /** Hand-calculation tolerance (spec amendment D, AC3). */
  private static final double KNOWN_TOL = 1e-9;

  /** Formula tolerance for the variance ratio (spec amendment D, AC4). */
  private static final double RATIO_TOL = 1e-12;

  private static final Set<String> TOP_LEVEL_FIELDS =
      Set.of("city", "currency", "seasons", "burn", "normal", "detrended", "ou");

  private static final Set<String> OU_FIELDS =
      Set.of(
          "targetSeasonYear",
          "paths",
          "seed",
          "accrualDays",
          "expectedPayoffGbp",
          "stdErrorGbp",
          "payoffStdDevGbp",
          "minPayoffGbp",
          "maxPayoffGbp",
          "meanIndexHddDegC",
          "sdIndexHddDegC",
          "indexQ05HddDegC",
          "indexQ50HddDegC",
          "indexQ95HddDegC",
          "model",
          "varianceRatio",
          "varianceRatioWithinBand");

  private static final Set<String> MODEL_FIELDS =
      Set.of(
          "fitFirstDay",
          "fitLastDay",
          "dayCount",
          "pairCount",
          "ar1Phi",
          "meanReversionPerDay",
          "trendDegCPerYear",
          "monthlySigmaC",
          "residualLag1Autocorrelation",
          "yearlyEffect");

  private static final Set<String> YEARLY_EFFECT_FIELDS =
      Set.of("sigmaUC", "seasonCount", "observedVarianceC2", "arImpliedVarianceC2");

  private static final LocalDate FIT_FIRST = LocalDate.of(2001, 1, 1);
  private static final LocalDate FIT_LAST = LocalDate.of(2010, 12, 31);

  @TempDir static Path root;

  @Autowired MockMvc mvc;

  private static Path dataDir() {
    return root.resolve("pricer-data");
  }

  /** {@code paris} is deliberately not configured; {@code nofile} is configured with no file. */
  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("pricer.data-dir", () -> dataDir().toString());
    for (String city : List.of("flat12", "nojuly", "trend", "winter", "nofile")) {
      registry.add("pricer.settlement-currency." + city, () -> "GBP");
    }
  }

  @BeforeAll
  static void writeFiles() throws Exception {
    Files.createDirectories(dataDir());
    writeCity(dataDir(), "flat12", flat12Days());
    writeCity(dataDir(), "nojuly", noJulyDays());
    writeCity(dataDir(), "trend", ApiTestSupport.trendPlusNoiseDays());
    writeCity(dataDir(), "winter", ApiTestSupport.winterDays());
  }

  /** T = 12 °C (Tmax 16, Tmin 8) on every day 2001-01-01..2010-12-31: 3,652 days (2 leap days). */
  private static List<DailyTemp> flat12Days() {
    List<DailyTemp> days = new ArrayList<>();
    addConstant(days, FIT_FIRST, FIT_LAST, 16.0, 8.0);
    return days;
  }

  /** As {@code flat12} but with every July removed: 3,342 days, July has no AR(1) residual. */
  private static List<DailyTemp> noJulyDays() {
    List<DailyTemp> days = new ArrayList<>();
    for (DailyTemp d : flat12Days()) {
      if (d.date().getMonth() != Month.JULY) {
        days.add(d);
      }
    }
    return days;
  }

  /** January call, seasons 2001..2010, target 2011, with the given {@code ou} object. */
  private static Map<String, Object> januaryRequest(
      String city, double strike, double tick, Object ou) {
    Map<String, Object> req = workedExampleRequest(city);
    req.put("strikeHddDegC", strike);
    req.put("tickGbpPerDegC", tick);
    req.put("firstSeasonYear", 2001);
    req.put("lastSeasonYear", 2010);
    req.put("targetSeasonYear", 2011);
    req.put("ou", ou);
    return req;
  }

  private static Map<String, Object> ou(Integer paths, Long seed) {
    Map<String, Object> ou = new LinkedHashMap<>();
    ou.put("paths", paths);
    ou.put("seed", seed);
    return ou;
  }

  private static HddContract januaryCall(double strike, double tick) {
    return new HddContract(
        ContractType.CALL,
        YearMonth.of(2001, 1),
        YearMonth.of(2001, 1),
        HddIndex.DEFAULT_BASE_C,
        strike,
        tick,
        OptionalDouble.empty(),
        OptionalInt.empty());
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

  private static void assertIntegral(long expected, JsonNode node, String field) {
    JsonNode value = node.get(field);
    assertNotNull(value, () -> "missing field " + field + " in " + node);
    assertTrue(value.isIntegralNumber(), () -> field + " is not an integer in " + node);
    assertEquals(expected, value.asLong(), field);
  }

  /** Asserts {@code text} names {@code word} on its own (not inside a longer word). */
  private static void assertNamesWord(String text, String word) {
    assertTrue(
        Pattern.compile("(?<![A-Za-z])" + Pattern.quote(word) + "(?![A-Za-z])")
            .matcher(text)
            .find(),
        () -> "expected '" + word + "' named in: " + text);
  }

  // ---------------------------------------------------------------------------------------------
  // AC1: no ou -> "ou": null, everything else unchanged
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac1_ouAbsentOrNull_200OuNull_otherFieldsAsLibrary() throws Exception {
    Map<String, Object> absent = januaryRequest("winter", 450.0, 20.0, null);
    absent.remove("ou");
    Map<String, Object> explicitNull = januaryRequest("winter", 450.0, 20.0, null);

    JsonNode r = assertOk(postPrice(mvc, absent));
    JsonNode rNull = assertOk(postPrice(mvc, explicitNull));

    assertEquals(TOP_LEVEL_FIELDS, fieldNames(r));
    assertTrue(r.get("ou").isNull(), () -> "ou should be null: " + r);
    assertEquals(r, rNull, "absent ou and \"ou\": null must give the same response");

    DailyTemps temps = DailyTemps.of(ApiTestSupport.winterDays());
    HddContract contract = januaryCall(450.0, 20.0);
    IndexDistributionResult plain = IndexDistributionAnalysis.run(contract, temps, 2001, 2010);
    assertBurn(plain.burn(), r.get("burn"));
    assertNormal(plain, r.get("normal"));
    DetrendedBurnResult detrendedBurn =
        DetrendedBurnAnalysis.run(contract, temps, 2001, 2010, 2011);
    assertBurn(detrendedBurn.burn(), r.get("detrended").get("burn"));
    assertNormal(
        IndexDistributionAnalysis.runDetrended(contract, temps, 2001, 2010, 2011),
        r.get("detrended").get("normal"));
  }

  @Test
  void amendmentD_ac11_ouRequested_everyOtherFieldIdenticalToNoOuResponse() throws Exception {
    Map<String, Object> without = januaryRequest("winter", 450.0, 20.0, null);
    without.remove("ou");
    JsonNode plain = assertOk(postPrice(mvc, without));
    JsonNode withOu = assertOk(postPrice(mvc, januaryRequest("winter", 450.0, 20.0, ou(500, 3L))));

    assertTrue(withOu.get("ou").isObject(), () -> "ou should be an object: " + withOu);
    ObjectNode rest = (ObjectNode) withOu.deepCopy();
    rest.remove("ou");
    ObjectNode plainRest = (ObjectNode) plain.deepCopy();
    plainRest.remove("ou");
    assertEquals(plainRest, rest, "adding ou must not change any other field");
  }

  // ---------------------------------------------------------------------------------------------
  // AC2: ou equals OuModelFit.fit + OuSimulation.price, bit for bit
  // ---------------------------------------------------------------------------------------------

  static Stream<Arguments> winterContracts() {
    Map<String, Object> call = januaryRequest("winter", 450.0, 20.0, ou(2000, 7L));
    Map<String, Object> put = januaryRequest("winter", 1800.0, 10.0, ou(1000, 11L));
    put.put("type", "PUT");
    put.put("firstMonth", "2001-11");
    put.put("lastMonth", "2002-03");
    put.put("capGbp", 5000.0);
    put.put("dailyHddDecimals", 1);
    return Stream.of(
        Arguments.of("Jan call K450 2000 paths seed 7", call, januaryCall(450.0, 20.0), 2000, 7L),
        Arguments.of(
            "Nov-Mar put K1800 cap 5000 1dp 1000 paths seed 11",
            put,
            new HddContract(
                ContractType.PUT,
                YearMonth.of(2001, 11),
                YearMonth.of(2002, 3),
                HddIndex.DEFAULT_BASE_C,
                1800.0,
                10.0,
                OptionalDouble.of(5000.0),
                OptionalInt.of(1)),
            1000,
            11L));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("winterContracts")
  void amendmentD_ac2_winterFixture_ouEqualsLibraryFitAndSimulationExactly(
      String label, Map<String, Object> request, HddContract contract, int paths, long seed)
      throws Exception {
    JsonNode r = assertOk(postPrice(mvc, request));

    DailyTemps temps = DailyTemps.of(ApiTestSupport.winterDays());
    OuModel model = OuModelFit.fit(temps, FIT_FIRST, FIT_LAST);
    OuYearlyEffect effect =
        OuYearlyEffect.estimate(model, temps, new OuFitWindow(FIT_FIRST, FIT_LAST), contract);
    OuSimulationResult sim = OuSimulation.price(model, contract, 2011, paths, seed, effect);
    double histSd =
        IndexDistributionAnalysis.runDetrended(contract, temps, 2001, 2010, 2011).sdIndexHddDegC();

    assertEquals(TOP_LEVEL_FIELDS, fieldNames(r));
    JsonNode ou = r.get("ou");
    assertNotNull(ou, "missing ou");
    assertTrue(ou.isObject(), () -> "ou is not an object: " + r);
    assertEquals(OU_FIELDS, fieldNames(ou));
    assertIntegral(2011, ou, "targetSeasonYear");
    assertIntegral(paths, ou, "paths");
    assertIntegral(seed, ou, "seed");
    assertIntegral(sim.accrualDays(), ou, "accrualDays");
    assertEquals(sim.expectedPayoffGbp(), num(ou, "expectedPayoffGbp"), "expectedPayoffGbp");
    assertEquals(sim.stdErrorGbp(), num(ou, "stdErrorGbp"), "stdErrorGbp");
    assertEquals(sim.payoffStdDevGbp(), num(ou, "payoffStdDevGbp"), "payoffStdDevGbp");
    assertEquals(sim.minPayoffGbp(), num(ou, "minPayoffGbp"), "minPayoffGbp");
    assertEquals(sim.maxPayoffGbp(), num(ou, "maxPayoffGbp"), "maxPayoffGbp");
    assertEquals(sim.meanIndexHddDegC(), num(ou, "meanIndexHddDegC"), "meanIndexHddDegC");
    assertEquals(sim.sdIndexHddDegC(), num(ou, "sdIndexHddDegC"), "sdIndexHddDegC");
    assertEquals(sim.indexQ05HddDegC(), num(ou, "indexQ05HddDegC"), "indexQ05HddDegC");
    assertEquals(sim.indexQ50HddDegC(), num(ou, "indexQ50HddDegC"), "indexQ50HddDegC");
    assertEquals(sim.indexQ95HddDegC(), num(ou, "indexQ95HddDegC"), "indexQ95HddDegC");

    Double ratio = OuVarianceRatio.ratio(sim.sdIndexHddDegC(), histSd);
    assertNotNull(ratio, "the winter fixture has a historical spread");
    assertEquals(ratio, num(ou, "varianceRatio"), "varianceRatio");
    assertTrue(ou.get("varianceRatioWithinBand").isBoolean(), () -> "band flag: " + ou);
    assertEquals(
        OuVarianceRatio.withinBand(ratio),
        ou.get("varianceRatioWithinBand").asBoolean(),
        "varianceRatioWithinBand");

    JsonNode m = ou.get("model");
    assertNotNull(m, "missing ou.model");
    assertEquals(MODEL_FIELDS, fieldNames(m));
    assertTrue(m.get("fitFirstDay").isString(), () -> "fitFirstDay is not a string: " + m);
    assertEquals("2001-01-01", m.get("fitFirstDay").asString());
    assertEquals(model.seasonal().firstDay().toString(), m.get("fitFirstDay").asString());
    assertTrue(m.get("fitLastDay").isString(), () -> "fitLastDay is not a string: " + m);
    assertEquals("2010-12-31", m.get("fitLastDay").asString());
    assertEquals(model.lastDay().toString(), m.get("fitLastDay").asString());
    assertIntegral(model.diagnostics().dayCount(), m, "dayCount");
    assertIntegral(model.diagnostics().pairCount(), m, "pairCount");
    assertEquals(model.ar1Phi(), num(m, "ar1Phi"), "ar1Phi");
    assertNullableNumber(model.meanReversionPerDay(), m, "meanReversionPerDay");
    assertEquals(
        model.seasonal().trendDegCPerYear(), num(m, "trendDegCPerYear"), "trendDegCPerYear");
    JsonNode sigmas = m.get("monthlySigmaC");
    assertTrue(sigmas.isArray(), () -> "monthlySigmaC is not an array: " + m);
    assertEquals(12, sigmas.size(), () -> "monthlySigmaC: " + sigmas);
    for (int k = 0; k < 12; k++) {
      assertTrue(sigmas.get(k).isNumber(), "monthlySigmaC[" + k + "] is not a number");
      assertEquals(
          model.monthlySigmaC().get(k), sigmas.get(k).asDouble(), "monthlySigmaC[" + k + "]");
    }
    assertNullableNumber(
        model.diagnostics().residualLag1Autocorrelation(), m, "residualLag1Autocorrelation");
    assertYearlyEffect(effect, m);
  }

  /** Asserts {@code model.yearlyEffect} has exactly the four fields and equals {@code expected}. */
  private static void assertYearlyEffect(OuYearlyEffect expected, JsonNode model) {
    JsonNode ye = model.get("yearlyEffect");
    assertNotNull(ye, () -> "missing ou.model.yearlyEffect in " + model);
    assertTrue(ye.isObject(), () -> "yearlyEffect is not an object: " + model);
    assertEquals(YEARLY_EFFECT_FIELDS, fieldNames(ye));
    assertEquals(expected.sigmaUC(), num(ye, "sigmaUC"), "sigmaUC");
    assertIntegral(expected.seasonCount(), ye, "seasonCount");
    assertNullableNumber(expected.observedVarianceC2(), ye, "observedVarianceC2");
    assertNullableNumber(expected.arImpliedVarianceC2(), ye, "arImpliedVarianceC2");
  }

  // ---------------------------------------------------------------------------------------------
  // AC3: noise-free known answer
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac3_flat12JanuaryCallK100_mean186_payoff1720_sd0_ratioNull() throws Exception {
    JsonNode r = assertOk(postPrice(mvc, januaryRequest("flat12", 100.0, 20.0, ou(50, 1L))));
    JsonNode ou = r.get("ou");
    assertNotNull(ou, "missing ou");
    assertEquals(OU_FIELDS, fieldNames(ou));

    // T = (16 + 8) / 2 = 12 every day: daily HDD 18 - 12 = 6, January index 31 x 6 = 186;
    // call payoff (186 - 100) x 20 = 1720 on every path.
    assertEquals(186.0, num(ou, "meanIndexHddDegC"), KNOWN_TOL);
    assertEquals(1720.0, num(ou, "expectedPayoffGbp"), KNOWN_TOL);
    assertEquals(0.0, num(ou, "sdIndexHddDegC"), KNOWN_TOL);
    assertEquals(31, ou.get("accrualDays").asInt());
    assertEquals(50, ou.get("paths").asInt());
    // historical (detrended) sd is exactly 0: every season index is equal
    assertEquals(0.0, num(r.get("detrended").get("normal"), "sdIndexHddDegC"));
    assertTrue(ou.get("varianceRatio").isNull(), () -> "varianceRatio should be null: " + ou);
    assertFalse(ou.get("varianceRatioWithinBand").asBoolean(), () -> "band flag: " + ou);
    assertTrue(ou.get("varianceRatioWithinBand").isBoolean(), () -> "band flag: " + ou);

    JsonNode m = ou.get("model");
    assertEquals(0.0, num(m, "ar1Phi"));
    assertTrue(m.get("meanReversionPerDay").isNull(), () -> "kappa should be null: " + m);
    assertTrue(m.get("residualLag1Autocorrelation").isNull(), () -> "lag-1 should be null: " + m);
    // 2001..2010 is 3,652 days (2004 and 2008 are leap years), one gap-free run: 3,651 pairs
    assertEquals(3652, m.get("dayCount").asInt());
    assertEquals(3651, m.get("pairCount").asInt());
    for (int k = 0; k < 12; k++) {
      assertEquals(0.0, m.get("monthlySigmaC").get(k).asDouble(), "monthlySigmaC[" + k + "]");
    }
  }

  // ---------------------------------------------------------------------------------------------
  // AC4: variance ratio end to end
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac4_winterFixture_varianceRatioIsSimOverDetrendedHistSdSquared()
      throws Exception {
    JsonNode r = assertOk(postPrice(mvc, januaryRequest("winter", 450.0, 20.0, ou(2000, 7L))));
    JsonNode ou = r.get("ou");
    double simSd = num(ou, "sdIndexHddDegC");
    double histSd = num(r.get("detrended").get("normal"), "sdIndexHddDegC");
    assertTrue(histSd > 0, "the winter fixture has a historical spread");

    double expected = (simSd / histSd) * (simSd / histSd);
    assertEquals(expected, num(ou, "varianceRatio"), RATIO_TOL * Math.max(1.0, expected));
    assertEquals(
        expected >= 0.8 && expected <= 1.2,
        ou.get("varianceRatioWithinBand").asBoolean(),
        () -> "band flag for ratio " + expected + ": " + ou);
  }

  // ---------------------------------------------------------------------------------------------
  // AC5: invalid ou -> 400 naming the field, before the city is checked or the file read
  // ---------------------------------------------------------------------------------------------

  static Stream<Arguments> invalidOu() {
    List<Arguments> cases = new ArrayList<>();
    for (String city : List.of("paris", "nofile")) {
      Map<String, Object> noSeed = new LinkedHashMap<>();
      noSeed.put("paths", 10);
      cases.add(Arguments.of(city, "seed missing", noSeed, 2011, List.of("ou.seed"), null));
      cases.add(Arguments.of(city, "seed null", ou(10, null), 2011, List.of("ou.seed"), null));
      for (int paths : new int[] {0, -1, 1, 200_001}) {
        cases.add(
            Arguments.of(city, "paths " + paths, ou(paths, 42L), 2011, List.of("paths"), 200_000));
      }
      Map<String, Object> unknown = new LinkedHashMap<>();
      unknown.put("seed", 42L);
      unknown.put("sed", 43L);
      cases.add(Arguments.of(city, "unknown field sed", unknown, 2011, List.of("sed"), null));
      cases.add(
          Arguments.of(
              city,
              "no targetSeasonYear",
              ou(10, 42L),
              null,
              List.of("ou", "targetSeasonYear"),
              null));
    }
    return cases.stream();
  }

  @ParameterizedTest(name = "[{index}] {0}: {1}")
  @MethodSource("invalidOu")
  void amendmentD_ac5_invalidOu_400InvalidRequestNamingField_beforeCityOrFile(
      String city,
      String label,
      Map<String, Object> ou,
      Integer target,
      List<String> named,
      Integer number)
      throws Exception {
    Map<String, Object> req = januaryRequest(city, 450.0, 20.0, ou);
    req.put("targetSeasonYear", target);

    String message = assertError(postPrice(mvc, req), 400, "invalid_request");

    for (String word : named) {
      assertNamesWord(message, word);
    }
    if (number != null) {
      assertMentionsNumber(message, number);
    }
  }

  static Stream<Arguments> wrongJsonTypes() {
    return Stream.of(
        Arguments.of("seed as string", "seed", "42", "seed"),
        Arguments.of("seed fractional", "seed", 1.5, "seed"),
        Arguments.of("seed boolean", "seed", true, "seed"),
        Arguments.of("seed 2^63", "seed", new BigInteger("9223372036854775808"), "seed"),
        Arguments.of("paths as string", "paths", "10", "paths"),
        Arguments.of("paths fractional", "paths", 1.5, "paths"),
        Arguments.of("ou a number", null, 5, "ou"),
        Arguments.of("ou an array", null, List.of(1), "ou"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("wrongJsonTypes")
  void amendmentD_ac5_ouWrongJsonType_400InvalidRequestNamingField(
      String label, String field, Object value, String named) throws Exception {
    Object ou;
    if (field == null) {
      ou = value;
    } else {
      Map<String, Object> map = new HashMap<>(ou(10, 42L));
      map.put(field, value);
      ou = map;
    }

    String message =
        assertError(
            postPrice(mvc, januaryRequest("flat12", 100.0, 20.0, ou)), 400, "invalid_request");

    assertContains(message, named);
  }

  // ---------------------------------------------------------------------------------------------
  // AC6: paths absent or null -> 100,000
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac6_pathsAbsent_100000PathsRunAndReported() throws Exception {
    Map<String, Object> ou = new LinkedHashMap<>();
    ou.put("seed", 5L);

    JsonNode r = assertOk(postPrice(mvc, januaryRequest("flat12", 100.0, 20.0, ou)));

    assertEquals(100_000, r.get("ou").get("paths").asInt());
    assertEquals(5L, r.get("ou").get("seed").asLong());
    assertEquals(1720.0, num(r.get("ou"), "expectedPayoffGbp"), KNOWN_TOL);
  }

  @Test
  void amendmentD_ac6_pathsNull_100000PathsRunAndReported() throws Exception {
    JsonNode r = assertOk(postPrice(mvc, januaryRequest("flat12", 100.0, 20.0, ou(null, 5L))));

    assertEquals(100_000, r.get("ou").get("paths").asInt());
  }

  // ---------------------------------------------------------------------------------------------
  // AC7: in-window target with ou -> the amendment A look-ahead 400
  // ---------------------------------------------------------------------------------------------

  static Stream<Arguments> ouWithInWindowTarget() {
    Map<String, Object> noSeed = new LinkedHashMap<>();
    noSeed.put("paths", 10);
    return Stream.of(
        Arguments.of("valid ou", ou(10, 42L)), Arguments.of("ou without seed", noSeed));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("ouWithInWindowTarget")
  void amendmentD_ac7_inWindowTargetWithOu_400LookAheadSameAsWithoutOu(
      String label, Map<String, Object> ou) throws Exception {
    Map<String, Object> without = januaryRequest("flat12", 100.0, 20.0, null);
    without.remove("ou");
    without.put("targetSeasonYear", 2005);
    String expected = assertError(postPrice(mvc, without), 400, "invalid_request");
    Map<String, Object> with = januaryRequest("flat12", 100.0, 20.0, ou);
    with.put("targetSeasonYear", 2005);

    String message = assertError(postPrice(mvc, with), 400, "invalid_request");

    assertContains(message, "look-ahead");
    assertEquals(expected, message);
  }

  // ---------------------------------------------------------------------------------------------
  // AC8: too few days or residuals for the fit -> 422 with the library's message
  // ---------------------------------------------------------------------------------------------

  static Stream<Arguments> unfittableFiles() {
    return Stream.of(
        Arguments.of("trend", ApiTestSupport.trendPlusNoiseDays()),
        Arguments.of("nojuly", noJulyDays()));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("unfittableFiles")
  void amendmentD_ac8_tooFewDaysOrResiduals_422DataErrorWithLibraryMessage(
      String city, List<DailyTemp> days) throws Exception {
    IllegalArgumentException library =
        assertThrows(
            IllegalArgumentException.class,
            () -> OuModelFit.fit(DailyTemps.of(days), FIT_FIRST, FIT_LAST));

    String message =
        assertError(
            postPrice(mvc, januaryRequest(city, 200.0, 20.0, ou(10, 42L))), 422, "data_error");

    assertEquals(library.getMessage(), message);
  }

  // ---------------------------------------------------------------------------------------------
  // AC9: window longer than 100 years -> 400 naming both season years
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac9_window1900to2000WithOu_400NamingFirstAndLastSeasonYear() throws Exception {
    Map<String, Object> req = januaryRequest("flat12", 100.0, 20.0, ou(10, 42L));
    req.put("firstSeasonYear", 1900);
    req.put("lastSeasonYear", 2000);
    req.put("targetSeasonYear", 2001);

    String message = assertError(postPrice(mvc, req), 400, "invalid_request");

    assertContains(message, "firstSeasonYear");
    assertContains(message, "lastSeasonYear");
  }

  @Test
  void amendmentD_ac9_window1900to2000WithoutOu_unchanged422MissingDay() throws Exception {
    Map<String, Object> req = januaryRequest("flat12", 100.0, 20.0, null);
    req.remove("ou");
    req.put("firstSeasonYear", 1900);
    req.put("lastSeasonYear", 2000);
    req.put("targetSeasonYear", 2001);

    // no OU window cap without ou: the library reports the missing 1900 data as before
    assertError(postPrice(mvc, req), 422, "data_error");
  }

  // ---------------------------------------------------------------------------------------------
  // AC10: reproducible
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentD_ac10_sameRequestTwice_identicalOu() throws Exception {
    Map<String, Object> req = januaryRequest("winter", 450.0, 20.0, ou(500, 3L));

    JsonNode first = assertOk(postPrice(mvc, req)).get("ou");
    JsonNode second = assertOk(postPrice(mvc, req)).get("ou");

    assertTrue(first.isObject(), () -> "ou should be an object: " + first);
    assertEquals(first, second);
  }

  // ---------------------------------------------------------------------------------------------
  // Review round 1 (quant): a hindcast season that crosses the year end must not feed the fit
  // ---------------------------------------------------------------------------------------------

  @Test
  void review1_novMarHindcastFirstMinusOne_fitStartsDayAfterTargetAccrualEnd() throws Exception {
    // seasons 2002..2011, target 2001 = Nov 2001 .. Mar 2002: its Jan-Mar 2002 days lie in the
    // calendar window from 2002-01-01, so the fit must start on 2002-04-01
    Map<String, Object> req = januaryRequest("winter", 1800.0, 10.0, ou(1000, 11L));
    req.put("type", "PUT");
    req.put("firstMonth", "2001-11");
    req.put("lastMonth", "2002-03");
    req.put("firstSeasonYear", 2002);
    req.put("lastSeasonYear", 2011);
    req.put("targetSeasonYear", 2001);
    HddContract contract =
        new HddContract(
            ContractType.PUT,
            YearMonth.of(2001, 11),
            YearMonth.of(2002, 3),
            HddIndex.DEFAULT_BASE_C,
            1800.0,
            10.0,
            OptionalDouble.empty(),
            OptionalInt.empty());

    JsonNode r = assertOk(postPrice(mvc, req));

    DailyTemps temps = DailyTemps.of(ApiTestSupport.winterDays());
    OuModel model = OuModelFit.fit(temps, LocalDate.of(2002, 4, 1), LocalDate.of(2011, 12, 31));
    OuYearlyEffect effect =
        OuYearlyEffect.estimate(
            model,
            temps,
            new OuFitWindow(LocalDate.of(2002, 4, 1), LocalDate.of(2011, 12, 31)),
            contract);
    OuSimulationResult sim = OuSimulation.price(model, contract, 2001, 1000, 11L, effect);
    JsonNode ou = r.get("ou");
    JsonNode m = ou.get("model");
    assertYearlyEffect(effect, m);
    assertEquals("2002-04-01", m.get("fitFirstDay").asString());
    assertEquals("2011-12-31", m.get("fitLastDay").asString());
    assertIntegral(model.diagnostics().dayCount(), m, "dayCount");
    assertEquals(model.ar1Phi(), num(m, "ar1Phi"), "ar1Phi");
    assertEquals(sim.expectedPayoffGbp(), num(ou, "expectedPayoffGbp"), "expectedPayoffGbp");
    assertEquals(sim.sdIndexHddDegC(), num(ou, "sdIndexHddDegC"), "sdIndexHddDegC");
  }

  @Test
  void review1_januaryHindcastFirstMinusOne_calendarWindowUnchanged() throws Exception {
    // target 2001 = Jan 2001 ends before the window 2002-01-01, so nothing is trimmed
    Map<String, Object> req = januaryRequest("winter", 450.0, 20.0, ou(500, 3L));
    req.put("firstSeasonYear", 2002);
    req.put("lastSeasonYear", 2011);
    req.put("targetSeasonYear", 2001);

    JsonNode m = assertOk(postPrice(mvc, req)).get("ou").get("model");

    assertEquals("2002-01-01", m.get("fitFirstDay").asString());
    assertEquals("2011-12-31", m.get("fitLastDay").asString());
  }

  // Review round 2 NITs: the other side of the trim boundary, and the new lower bound on paths

  @Test
  void review2_novMarHindcastFirstMinusTwo_calendarWindowUnchanged() throws Exception {
    // target 2000 = Nov 2000 .. Mar 2001 ends before the window 2002-01-01: nothing is trimmed
    Map<String, Object> req = januaryRequest("winter", 1800.0, 10.0, ou(500, 3L));
    req.put("type", "PUT");
    req.put("firstMonth", "2001-11");
    req.put("lastMonth", "2002-03");
    req.put("firstSeasonYear", 2002);
    req.put("lastSeasonYear", 2011);
    req.put("targetSeasonYear", 2000);

    JsonNode m = assertOk(postPrice(mvc, req)).get("ou").get("model");

    assertEquals("2002-01-01", m.get("fitFirstDay").asString());
    assertEquals("2011-12-31", m.get("fitLastDay").asString());
  }

  @Test
  void review2_twoPaths_accepted_finiteStandardError() throws Exception {
    JsonNode ou =
        assertOk(postPrice(mvc, januaryRequest("winter", 450.0, 20.0, ou(2, 9L)))).get("ou");

    assertIntegral(2, ou, "paths");
    assertTrue(Double.isFinite(num(ou, "stdErrorGbp")), () -> "stdErrorGbp: " + ou);
  }

  // ---------------------------------------------------------------------------------------------
  // Spec 007 amendment A, AC7: ou.model.yearlyEffect and the price with the effect
  // ---------------------------------------------------------------------------------------------

  @Test
  void amendmentA_ac7_winterJanuaryCallTenSeasons_yearlyEffectEqualsEstimate_priceBitIdentical()
      throws Exception {
    JsonNode r = assertOk(postPrice(mvc, januaryRequest("winter", 450.0, 20.0, ou(2000, 7L))));

    DailyTemps temps = DailyTemps.of(ApiTestSupport.winterDays());
    HddContract contract = januaryCall(450.0, 20.0);
    OuModel model = OuModelFit.fit(temps, FIT_FIRST, FIT_LAST);
    OuYearlyEffect effect =
        OuYearlyEffect.estimate(model, temps, new OuFitWindow(FIT_FIRST, FIT_LAST), contract);
    OuSimulationResult sim = OuSimulation.price(model, contract, 2011, 2000, 7L, effect);

    // January 2001..2010 all lie in the window with every day: 10 seasons, enough to estimate
    assertEquals(10, effect.seasonCount(), "library seasonCount");
    // a zero estimate would not show whether the effect reaches the price
    assertTrue(effect.sigmaUC() > 0, () -> "fixture should give sigmaUC > 0: " + effect);
    JsonNode ou = r.get("ou");
    JsonNode ye = ou.get("model").get("yearlyEffect");
    assertNotNull(ye, () -> "missing ou.model.yearlyEffect: " + ou);
    assertEquals(YEARLY_EFFECT_FIELDS, fieldNames(ye));
    assertIntegral(10, ye, "seasonCount");
    assertTrue(ye.get("observedVarianceC2").isNumber(), () -> "observed: " + ye);
    assertTrue(ye.get("arImpliedVarianceC2").isNumber(), () -> "AR-implied: " + ye);
    assertYearlyEffect(effect, ou.get("model"));
    assertEquals(sim.expectedPayoffGbp(), num(ou, "expectedPayoffGbp"), "expectedPayoffGbp");
    assertEquals(sim.stdErrorGbp(), num(ou, "stdErrorGbp"), "stdErrorGbp");
    assertEquals(sim.meanIndexHddDegC(), num(ou, "meanIndexHddDegC"), "meanIndexHddDegC");
    assertEquals(sim.sdIndexHddDegC(), num(ou, "sdIndexHddDegC"), "sdIndexHddDegC");
    assertEquals(sim.indexQ05HddDegC(), num(ou, "indexQ05HddDegC"), "indexQ05HddDegC");
    assertEquals(sim.indexQ95HddDegC(), num(ou, "indexQ95HddDegC"), "indexQ95HddDegC");
  }

  @Test
  void amendmentA_ac7_flat12JanuaryCall_yearlyEffectSigmaExactlyZeroTenSeasons() throws Exception {
    JsonNode r = assertOk(postPrice(mvc, januaryRequest("flat12", 100.0, 20.0, ou(50, 1L))));
    JsonNode ye = r.get("ou").get("model").get("yearlyEffect");

    assertNotNull(ye, () -> "missing ou.model.yearlyEffect: " + r);
    assertEquals(YEARLY_EFFECT_FIELDS, fieldNames(ye));
    // noise-free T = 12: exact-fit rule (amendment A planner finding 6) gives exactly 0
    assertEquals(0.0, num(ye, "sigmaUC"), 0.0, "sigmaUC");
    assertIntegral(10, ye, "seasonCount");
    assertTrue(ye.get("observedVarianceC2").isNumber(), () -> "observed reported: " + ye);
    assertTrue(ye.get("arImpliedVarianceC2").isNumber(), () -> "AR-implied reported: " + ye);
  }
}
