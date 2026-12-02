package com.weatherderivatives.pricer.adapter.out.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.adapter.out.file.ParquetFixtures.Row;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Spec 009b AC4: {@link ParquetTemperatureSource} translates the loader's invalid-name and
 * missing-file errors into the domain {@link CityNotFoundException}, and passes bad data through
 * unchanged. Every file is written into a {@link TempDir}.
 */
class ParquetTemperatureSourceTest {

  @TempDir Path dataDir;

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  @Test
  void ac4_invalidName_cityNotFoundWithIllegalArgumentCause() {
    ParquetTemperatureSource source = new ParquetTemperatureSource(dataDir);

    CityNotFoundException e = assertThrows(CityNotFoundException.class, () -> source.load("../x"));

    assertEquals("no data for city: ../x", e.getMessage());
    IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
    assertMessageContains(cause, "../x");
  }

  @Test
  void ac4_missingFile_cityNotFoundWithCityFileNotFoundCause() {
    ParquetTemperatureSource source = new ParquetTemperatureSource(dataDir);

    CityNotFoundException e = assertThrows(CityNotFoundException.class, () -> source.load("oslo"));

    assertEquals("no data for city: oslo", e.getMessage());
    CityFileNotFoundException cause =
        assertInstanceOf(CityFileNotFoundException.class, e.getCause());
    assertMessageContains(cause, "oslo.parquet");
  }

  @Test
  void ac4_corruptFile_temperatureDataExceptionUnchanged() throws IOException {
    Files.writeString(dataDir.resolve("garbage.parquet"), "this is not a parquet file");
    ParquetTemperatureSource source = new ParquetTemperatureSource(dataDir);

    TemperatureDataException e =
        assertThrows(TemperatureDataException.class, () -> source.load("garbage"));

    assertFalse(e instanceof CityFileNotFoundException, () -> "not a missing file: " + e);
    // the loader's own message, naming the file
    assertMessageContains(e, "cannot read temperature file: ");
    assertMessageContains(e, "garbage.parquet");
  }

  @Test
  void ac4_goodFile_sameDailyTempsAsLoader() {
    List<Row> rows =
        List.of(
            new Row(LocalDate.of(2024, 2, 29), 12.345678901234567, -3.1),
            new Row(LocalDate.of(2023, 12, 31), 0.1, -0.30000000000000004),
            new Row(LocalDate.of(2024, 1, 1), -1.0E-12, -40.25));
    ParquetFixtures.writeTemps(dataDir.resolve("london.parquet"), rows);
    DailyTemps expected = new ParquetTemperatureLoader(dataDir).load("london");

    DailyTemps actual = new ParquetTemperatureSource(dataDir).load("london");

    assertEquals(expected.size(), actual.size());
    for (Row r : rows) {
      // DailyTemp is a record: equality is exact on tmaxC and tminC
      assertEquals(expected.get(r.date()), actual.get(r.date()), r.date()::toString);
    }
  }
}
