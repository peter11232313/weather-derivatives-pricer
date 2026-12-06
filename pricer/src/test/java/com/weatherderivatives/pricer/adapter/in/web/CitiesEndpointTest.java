package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.JSON;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertError;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertOk;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.body;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.writeCity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/**
 * Spec 006 amendment F through {@code GET /cities}: AC1 (ranges, counts, order, the missing-file
 * city) and AC4 (exact field sets, query parameters ignored, 405 and 406).
 *
 * <p>Fixture cities: {@code london}, simulated days 2001-01-01..2030-12-31 with no gap; {@code
 * gappy}, the same days without 2013-01-15; {@code nofile}, configured with no file.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CitiesEndpointTest {

  /** Top-level fields of the response, in order. */
  static final List<String> TOP_LEVEL_FIELDS = List.of("cities");

  /** Fields of each city object, in order (CityDto). */
  static final List<String> CITY_FIELDS =
      List.of(
          "city",
          "currency",
          "dataAvailable",
          "firstDay",
          "lastDay",
          "dayCount",
          "unavailableReason");

  @TempDir static Path root;

  @Autowired MockMvc mvc;

  private static Path dataDir() {
    return root.resolve("pricer-data");
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("pricer.data-dir", () -> dataDir().toString());
    for (String city : List.of("gappy", "london", "nofile")) {
      registry.add("pricer.settlement-currency." + city, () -> "GBP");
    }
  }

  private static List<DailyTemp> fullDays() {
    return BacktestFixtures.simulatedDays(
        LocalDate.of(2001, 1, 1), LocalDate.of(2030, 12, 31), BacktestFixtures.DATA_SEED);
  }

  @BeforeAll
  static void writeFiles() throws Exception {
    Files.createDirectories(dataDir());
    writeCity(dataDir(), "london", fullDays());
    writeCity(dataDir(), "gappy", BacktestFixtures.without(fullDays(), LocalDate.of(2013, 1, 15)));
  }

  static MockHttpServletResponse getCities(MockMvc mvc) throws Exception {
    return mvc.perform(get("/cities")).andReturn().getResponse();
  }

  /** The {@code cities} array of a 200 response. */
  static JsonNode cities(MockHttpServletResponse response) throws Exception {
    JsonNode cities = assertOk(response).get("cities");
    assertNotNull(cities, "missing cities");
    assertTrue(cities.isArray(), () -> "cities is not an array: " + cities);
    return cities;
  }

  static List<String> names(JsonNode node) {
    return new ArrayList<>(node.propertyNames());
  }

  /** The city names in response order. */
  static List<String> cityNames(JsonNode cities) {
    List<String> out = new ArrayList<>();
    for (JsonNode c : cities) {
      out.add(c.get("city").asString());
    }
    return out;
  }

  /** Asserts an available city: dates as ISO strings, an integral count, a null reason. */
  static void assertAvailable(
      JsonNode city, String name, String firstDay, String lastDay, int dayCount) {
    assertEquals(name, city.get("city").asString(), () -> "city: " + city);
    assertEquals("GBP", city.get("currency").asString(), () -> "currency: " + city);
    assertTrue(city.get("dataAvailable").isBoolean(), () -> "dataAvailable: " + city);
    assertTrue(city.get("dataAvailable").asBoolean(), () -> "dataAvailable: " + city);
    assertTrue(city.get("firstDay").isString(), () -> "firstDay: " + city);
    assertEquals(firstDay, city.get("firstDay").asString(), () -> "firstDay: " + city);
    assertTrue(city.get("lastDay").isString(), () -> "lastDay: " + city);
    assertEquals(lastDay, city.get("lastDay").asString(), () -> "lastDay: " + city);
    assertTrue(city.get("dayCount").isIntegralNumber(), () -> "dayCount: " + city);
    assertEquals(dayCount, city.get("dayCount").asInt(), () -> "dayCount: " + city);
    assertTrue(city.get("unavailableReason").isNull(), () -> "unavailableReason: " + city);
  }

  /** Asserts an unavailable city: the reason code and JSON-null range and count. */
  static void assertUnavailable(JsonNode city, String name, String reason) {
    assertEquals(name, city.get("city").asString(), () -> "city: " + city);
    assertEquals("GBP", city.get("currency").asString(), () -> "currency: " + city);
    assertTrue(city.get("dataAvailable").isBoolean(), () -> "dataAvailable: " + city);
    assertFalse(city.get("dataAvailable").asBoolean(), () -> "dataAvailable: " + city);
    assertEquals(reason, city.get("unavailableReason").asString(), () -> "reason: " + city);
    for (String field : List.of("firstDay", "lastDay", "dayCount")) {
      JsonNode value = city.get(field);
      assertNotNull(value, () -> "missing " + field + ": " + city);
      assertTrue(value.isNull(), () -> field + " must be JSON null: " + city);
    }
  }

  // --- AC1: ranges, counts and order ------------------------------------------------------------

  @Test
  void amendmentF_ac1_threeConfiguredCities_200SortedByName() throws Exception {
    JsonNode cities = cities(getCities(mvc));
    assertEquals(List.of("gappy", "london", "nofile"), cityNames(cities), cities::toString);
  }

  @Test
  void amendmentF_ac1_london_fullRangeAndDayCount10957() throws Exception {
    // 2001-01-01..2030-12-31: 30 × 365 + 7 leap days (2004, 2008, ..., 2028) = 10,957
    JsonNode london = cities(getCities(mvc)).get(1);
    assertAvailable(london, "london", "2001-01-01", "2030-12-31", 10_957);
  }

  @Test
  void amendmentF_ac1_gappy_oneGap_sameRangeDayCount10956() throws Exception {
    // the london days without 2013-01-15: 10,957 − 1 = 10,956, range unchanged
    JsonNode gappy = cities(getCities(mvc)).get(0);
    assertAvailable(gappy, "gappy", "2001-01-01", "2030-12-31", 10_956);
  }

  @Test
  void amendmentF_ac1_nofile_unavailableNoData_nullRangeAndCount() throws Exception {
    JsonNode nofile = cities(getCities(mvc)).get(2);
    assertUnavailable(nofile, "nofile", "no_data");
  }

  // --- AC4: exact field set, strict JSON ---------------------------------------------------------

  @Test
  void amendmentF_ac4_exactFieldSets_topLevelAndEveryCityInOrder() throws Exception {
    JsonNode top = assertOk(getCities(mvc));
    assertEquals(TOP_LEVEL_FIELDS, names(top), top::toString);
    JsonNode cities = top.get("cities");
    assertEquals(3, cities.size(), cities::toString);
    for (JsonNode city : cities) {
      assertEquals(CITY_FIELDS, names(city), city::toString);
    }
  }

  @Test
  void amendmentF_ac4_queryParametersIgnored_byteIdenticalBody() throws Exception {
    MockHttpServletResponse plain = getCities(mvc);
    MockHttpServletResponse withQuery =
        mvc.perform(get("/cities").param("x", "1").param("city", "paris"))
            .andReturn()
            .getResponse();
    assertOk(plain);
    assertOk(withQuery);
    assertEquals(body(plain), body(withQuery));
  }

  @Test
  void amendmentF_ac4_postCities_405MethodNotAllowedWithAllowGet() throws Exception {
    MockHttpServletResponse response =
        mvc.perform(post("/cities").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andReturn()
            .getResponse();
    assertError(response, 405, "method_not_allowed");
    String allow = response.getHeader("Allow");
    assertNotNull(allow, "405 must carry an Allow header (RFC 9110)");
    assertTrue(allow.contains("GET"), () -> "Allow header was: " + allow);
  }

  @Test
  void amendmentF_ac4_acceptTextPlain_406NotAcceptable() throws Exception {
    // the endpoint exists and serves JSON ...
    MockHttpServletResponse json =
        mvc.perform(get("/cities").accept(MediaType.APPLICATION_JSON)).andReturn().getResponse();
    assertOk(json);
    // ... but not text: status only, the client refused JSON so no error body can be sent
    MockHttpServletResponse text =
        mvc.perform(get("/cities").accept(MediaType.TEXT_PLAIN)).andReturn().getResponse();
    assertEquals(406, text.getStatus(), () -> "status was " + text.getStatus());
  }

  @Test
  void amendmentF_ac4_responseIsJson() throws Exception {
    MockHttpServletResponse response = getCities(mvc);
    assertOk(response);
    String contentType = response.getContentType();
    assertNotNull(contentType, "no content type");
    assertTrue(
        MediaType.parseMediaType(contentType).isCompatibleWith(MediaType.APPLICATION_JSON),
        () -> "content type was " + contentType);
    assertTrue(JSON.readTree(body(response)).isObject());
  }
}
