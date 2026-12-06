package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.body;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.writeCity;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.CITY_FIELDS;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.assertAvailable;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.assertUnavailable;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.cities;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.cityNames;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.getCities;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.names;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.weatherderivatives.pricer.adapter.out.file.ParquetFixtures;
import com.weatherderivatives.pricer.adapter.out.file.ParquetFixtures.Row;
import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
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
 * Spec 006 amendment F AC2: a file that fails the loader's checks marks only that city {@code
 * "data_error"}, with no loader detail in the body. Planner finding (owner OK): a zero-row file
 * loads as an empty series and is also {@code "data_error"}.
 *
 * <p>Fixture cities: {@code bad}, one row with Tmin 6.0 &gt; Tmax 5.0; {@code empty}, zero rows
 * with the correct schema; {@code london}, simulated days 2001-01-01..2001-12-31; {@code nofile},
 * configured with no file.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CitiesEndpointDataErrorTest {

  @TempDir static Path root;

  @Autowired MockMvc mvc;

  private static Path dataDir() {
    return root.resolve("pricer-data");
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("pricer.data-dir", () -> dataDir().toString());
    for (String city : List.of("bad", "empty", "london", "nofile")) {
      registry.add("pricer.settlement-currency." + city, () -> "GBP");
    }
  }

  @BeforeAll
  static void writeFiles() throws Exception {
    Files.createDirectories(dataDir());
    ParquetFixtures.writeTemps(
        dataDir().resolve("bad.parquet"), List.of(new Row(LocalDate.of(2024, 3, 31), 5.0, 6.0)));
    ParquetFixtures.writeTemps(dataDir().resolve("empty.parquet"), List.of());
    writeCity(
        dataDir(),
        "london",
        BacktestFixtures.simulatedDays(
            LocalDate.of(2001, 1, 1), LocalDate.of(2001, 12, 31), BacktestFixtures.DATA_SEED));
  }

  @Test
  void amendmentF_ac2_tminAboveTmax_badIsDataError_othersUnaffected() throws Exception {
    JsonNode cities = cities(getCities(mvc));
    assertEquals(List.of("bad", "empty", "london", "nofile"), cityNames(cities), cities::toString);
    for (JsonNode city : cities) {
      assertEquals(CITY_FIELDS, names(city), city::toString);
    }
    assertUnavailable(cities.get(0), "bad", "data_error");
    // 2001 is not a leap year: 365 days
    assertAvailable(cities.get(2), "london", "2001-01-01", "2001-12-31", 365);
    assertUnavailable(cities.get(3), "nofile", "no_data");
  }

  @Test
  void amendmentF_ac2_zeroRowFile_emptyIsDataError() throws Exception {
    JsonNode cities = cities(getCities(mvc));
    assertUnavailable(cities.get(1), "empty", "data_error");
  }

  @Test
  void amendmentF_ac2_bodyHasNoFilePathOrLoaderDetail() throws Exception {
    MockHttpServletResponse response = getCities(mvc);
    cities(response);
    String text = body(response);
    String lower = text.toLowerCase(Locale.ROOT);
    String dir = dataDir().toString();
    for (String leak :
        List.of(
            dir,
            dir.replace("\\", "\\\\"),
            dir.replace('\\', '/'),
            "pricer-data",
            ".parquet",
            "tmin",
            "tmax",
            "2024-03-31",
            "exception")) {
      assertFalse(
          lower.contains(leak.toLowerCase(Locale.ROOT)),
          () -> "response leaks '" + leak + "': " + text);
    }
  }
}
