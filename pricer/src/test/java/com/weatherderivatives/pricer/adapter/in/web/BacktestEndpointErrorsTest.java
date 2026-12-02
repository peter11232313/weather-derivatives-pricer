package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertContains;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertError;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.postBacktest;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.writeCity;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Spec 006 amendment E error criteria through {@code POST /backtest}: the 400s that come before the
 * data are read (AC5), and the 404 / 422 at and after the load (AC6).
 *
 * <p>Fixture cities: {@code gappy}, the simulated days 2001-01-01..2030-12-31 without 2013-01-15;
 * {@code nofile}, configured with no file; {@code paris}, not configured at all.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BacktestEndpointErrorsTest {

  private static final LocalDate GAP = LocalDate.of(2013, 1, 15);

  @TempDir static Path root;

  @Autowired MockMvc mvc;

  private static Path dataDir() {
    return root.resolve("pricer-data");
  }

  /** {@code paris} is deliberately not configured; {@code nofile} is configured with no file. */
  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("pricer.data-dir", () -> dataDir().toString());
    for (String city : List.of("gappy", "nofile")) {
      registry.add("pricer.settlement-currency." + city, () -> "GBP");
    }
  }

  @BeforeAll
  static void writeFiles() throws Exception {
    Files.createDirectories(dataDir());
    writeCity(dataDir(), "gappy", BacktestFixtures.without(BacktestEndpointTest.simDays(), GAP));
  }

  private MockHttpServletResponse send(Map<String, Object> request) throws Exception {
    return postBacktest(mvc, request);
  }

  private static Map<String, Object> valid(String city) {
    return BacktestEndpointTest.request(city, 2001, 2011, 2014, null);
  }

  private static Map<String, Object> edited(Consumer<Map<String, Object>> edit) {
    Map<String, Object> req = valid("paris");
    edit.accept(req);
    return req;
  }

  // --- AC5: each pre-load error gives its 400 for an unknown city -----------------------------

  static Stream<Arguments> preLoadErrorsForParis() {
    Map<String, Object> unknownInOu = BacktestEndpointTest.ou(10, 42L);
    unknownInOu.put("pathz", 10);
    return Stream.of(
        Arguments.of(
            "first target after last",
            edited(r -> r.put("firstTargetSeasonYear", 2015)),
            "firstTargetSeasonYear 2015 is after lastTargetSeasonYear 2014"),
        Arguments.of(
            "9 training seasons",
            edited(r -> r.put("firstTargetSeasonYear", 2010)),
            "firstTargetSeasonYear 2010 needs at least 10 training seasons from firstSeasonYear"
                + " 2001 but has 9"),
        Arguments.of(
            "ou without seed",
            edited(r -> r.put("ou", BacktestEndpointTest.ou(10, null))),
            "missing required field: ou.seed"),
        Arguments.of(
            "ou.paths 1",
            edited(r -> r.put("ou", BacktestEndpointTest.ou(1, 42L))),
            "ou.paths must be between 2 and 200000, got 1 (one path has no standard error)"),
        Arguments.of(
            "budget overflow",
            edited(r -> {
              r.put("lastTargetSeasonYear", 2036);
              r.put("ou", BacktestEndpointTest.ou(20_000, 42L));
            }),
            "ou.paths * target seasons must be at most 500000, got 20000 * 26 = 520000"
                + " (targets 2011..2036); lower ou.paths or the target range"),
        Arguments.of(
            "fit window over 100 years",
            edited(r -> {
              r.put("firstSeasonYear", 1900);
              r.put("firstTargetSeasonYear", 1910);
              r.put("lastTargetSeasonYear", 2001);
              r.put("ou", BacktestEndpointTest.ou(2, 42L));
            }),
            "ou fit window firstSeasonYear..lastTargetSeasonYear - 1 (1900..2000) spans 101"
                + " calendar years; at most 100 allowed"),
        Arguments.of(
            "unknown top-level field",
            edited(r -> r.put("strikeHdd", 400.0)),
            "unknown field: strikeHdd"),
        Arguments.of(
            "unknown field inside ou",
            edited(r -> r.put("ou", unknownInOu)),
            "unknown field: pathz"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("preLoadErrorsForParis")
  void ac5_preLoadErrorForUnknownCity_its400NotA404(
      String label, Map<String, Object> request, String expected) throws Exception {
    assertEquals(expected, assertError(send(request), 400, "invalid_request"), label);
  }

  @ParameterizedTest(name = "[{index}] missing {0}")
  @ValueSource(
      strings = {
        "city",
        "type",
        "firstMonth",
        "lastMonth",
        "strikeHddDegC",
        "tickGbpPerDegC",
        "firstSeasonYear",
        "firstTargetSeasonYear",
        "lastTargetSeasonYear",
      })
  void ac5_missingRequiredField_400NamingField(String field) throws Exception {
    Map<String, Object> req = valid("gappy");
    req.remove(field);

    assertEquals(
        "missing required field: " + field, assertError(send(req), 400, "invalid_request"));
  }

  @Test
  void ac5_invalidTerm_400LibraryMessage() throws Exception {
    Map<String, Object> req = valid("gappy");
    req.put("tickGbpPerDegC", 0.0);

    assertEquals(
        "tickGbpPerDegC must be finite and > 0 but was 0.0",
        assertError(send(req), 400, "invalid_request"));
  }

  @Test
  void ac5_invalidTermAndMissingSeasonYear_termMessageFirst() throws Exception {
    Map<String, Object> req = valid("gappy");
    req.put("tickGbpPerDegC", 0.0);
    req.remove("firstSeasonYear");

    assertEquals(
        "tickGbpPerDegC must be finite and > 0 but was 0.0",
        assertError(send(req), 400, "invalid_request"));
  }

  @Test
  void ac5_missingSeasonYearAndRangeError_missingFieldFirst() throws Exception {
    Map<String, Object> req = valid("paris");
    req.remove("lastTargetSeasonYear");
    req.put("firstTargetSeasonYear", 2005);

    assertEquals(
        "missing required field: lastTargetSeasonYear",
        assertError(send(req), 400, "invalid_request"));
  }

  @Test
  void ac5_nullBody_400() throws Exception {
    assertError(postBacktest(mvc, "null"), 400, "invalid_request");
  }

  // --- AC6: errors at and after the load ------------------------------------------------------

  @Test
  void ac6_unconfiguredCity_404SameTextAsPrice() throws Exception {
    String message = assertError(send(valid("paris")), 404, "city_not_found");

    assertEquals(
        "no settlement currency configured for city: paris; configured cities: gappy, london,"
            + " nofile",
        message);
  }

  @Test
  void ac6_configuredCityWithoutFile_404NoDataForCity() throws Exception {
    assertEquals(
        "no data for city: nofile", assertError(send(valid("nofile")), 404, "city_not_found"));
  }

  @Test
  void ac6_targetSeasonWithMissingDay_422NamingSeasonAndDate() throws Exception {
    String message = assertError(send(valid("gappy")), 422, "data_error");

    assertContains(message, "season 2013");
    assertContains(message, "2013-01-15");
  }
}
