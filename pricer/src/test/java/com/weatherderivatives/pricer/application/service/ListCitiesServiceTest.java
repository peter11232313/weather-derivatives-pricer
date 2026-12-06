package com.weatherderivatives.pricer.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.weatherderivatives.pricer.application.port.in.CityData;
import com.weatherderivatives.pricer.application.port.in.CityData.DataRange;
import com.weatherderivatives.pricer.application.port.in.CityData.UnavailableReason;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Spec 006 amendment F AC5 through {@link ListCitiesService}, without Spring: hand-written {@link
 * TemperatureSource} fakes as in {@code RunBacktestServiceTest}.
 */
class ListCitiesServiceTest {

  /** A source that fails the test if it is read. */
  private static final TemperatureSource MUST_NOT_READ =
      city -> {
        throw new AssertionError("the source must not be read, but was for: " + city);
      };

  /** A fake source: one behaviour per city, recording every load in call order. */
  private static final class RecordingSource implements TemperatureSource {
    private final Map<String, Supplier<DailyTemps>> byCity = new LinkedHashMap<>();
    final List<String> loads = new ArrayList<>();

    RecordingSource on(String city, Supplier<DailyTemps> behaviour) {
      byCity.put(city, behaviour);
      return this;
    }

    @Override
    public DailyTemps load(String city) {
      loads.add(city);
      Supplier<DailyTemps> behaviour = byCity.get(city);
      if (behaviour == null) {
        throw new AssertionError("unexpected load of " + city);
      }
      return behaviour.get();
    }
  }

  private static DailyTemps temps(LocalDate... dates) {
    List<DailyTemp> days = new ArrayList<>();
    for (LocalDate d : dates) {
      days.add(new DailyTemp(d, 10.0, 2.0));
    }
    return DailyTemps.of(days);
  }

  /** Days 2001-01-03, 2001-01-01, 2001-01-02, out of order on purpose. */
  private static DailyTemps threeDays() {
    return temps(LocalDate.of(2001, 1, 3), LocalDate.of(2001, 1, 1), LocalDate.of(2001, 1, 2));
  }

  private static final DataRange THREE_DAYS =
      new DataRange(LocalDate.of(2001, 1, 1), LocalDate.of(2001, 1, 3), 3);

  @Test
  void amendmentF_ac5_available_rangeAndDayCountFromSeries() {
    RecordingSource source = new RecordingSource().on("london", ListCitiesServiceTest::threeDays);
    List<CityData> result = new ListCitiesService(source, Map.of("london", "GBP")).listCities();
    assertEquals(List.of(CityData.available("london", "GBP", THREE_DAYS)), result);
  }

  @Test
  void amendmentF_ac5_availableWithGap_dayCountBelowSpan() {
    // 2024-02-28 and 2024-03-01 across the leap day, 2024-02-29 missing: span 3 days, count 2
    RecordingSource source =
        new RecordingSource()
            .on("london", () -> temps(LocalDate.of(2024, 3, 1), LocalDate.of(2024, 2, 28)));
    List<CityData> result = new ListCitiesService(source, Map.of("london", "GBP")).listCities();
    DataRange range = new DataRange(LocalDate.of(2024, 2, 28), LocalDate.of(2024, 3, 1), 2);
    assertEquals(List.of(CityData.available("london", "GBP", range)), result);
  }

  @Test
  void amendmentF_ac5_cityNotFound_noData() {
    // the message is misleading on purpose: the service maps the type, never the message
    RecordingSource source =
        new RecordingSource()
            .on(
                "london",
                () -> {
                  throw new CityNotFoundException("data_error: tmin_c > tmax_c");
                });
    List<CityData> result = new ListCitiesService(source, Map.of("london", "GBP")).listCities();
    assertEquals(List.of(CityData.unavailable("london", "GBP", UnavailableReason.NO_DATA)), result);
  }

  @Test
  void amendmentF_ac5_temperatureDataException_dataError() {
    RecordingSource source =
        new RecordingSource()
            .on(
                "london",
                () -> {
                  throw new TemperatureDataException("no data for city: london");
                });
    List<CityData> result = new ListCitiesService(source, Map.of("london", "GBP")).listCities();
    assertEquals(
        List.of(CityData.unavailable("london", "GBP", UnavailableReason.DATA_ERROR)), result);
  }

  @Test
  void amendmentF_ac5_emptySeries_dataError() {
    // planner finding (owner OK): a zero-row file loads as an empty series -> data_error
    RecordingSource source = new RecordingSource().on("london", () -> DailyTemps.of(List.of()));
    List<CityData> result = new ListCitiesService(source, Map.of("london", "GBP")).listCities();
    assertEquals(
        List.of(CityData.unavailable("london", "GBP", UnavailableReason.DATA_ERROR)), result);
  }

  @Test
  void amendmentF_ac5_otherRuntimeException_propagatesUnchanged() {
    IllegalStateException boom = new IllegalStateException("boom");
    RecordingSource source =
        new RecordingSource()
            .on(
                "london",
                () -> {
                  throw boom;
                });
    ListCitiesService service = new ListCitiesService(source, Map.of("london", "GBP"));
    assertSame(boom, assertThrows(IllegalStateException.class, service::listCities));
  }

  @Test
  void amendmentF_ac5_sorting_resultAndLoadsInCityNameOrder() {
    RecordingSource source =
        new RecordingSource()
            .on("zurich", ListCitiesServiceTest::threeDays)
            .on("amsterdam", ListCitiesServiceTest::threeDays)
            .on("london", ListCitiesServiceTest::threeDays);
    Map<String, String> currencies = new LinkedHashMap<>();
    currencies.put("zurich", "GBP");
    currencies.put("amsterdam", "GBP");
    currencies.put("london", "GBP");
    List<CityData> result = new ListCitiesService(source, currencies).listCities();
    assertEquals(
        List.of("amsterdam", "london", "zurich"), result.stream().map(CityData::city).toList());
    assertEquals(List.of("amsterdam", "london", "zurich"), source.loads);
  }

  @Test
  void amendmentF_ac5_currencyFromMap_notValidatedByService() {
    RecordingSource source = new RecordingSource().on("paris", ListCitiesServiceTest::threeDays);
    List<CityData> result = new ListCitiesService(source, Map.of("paris", "EUR")).listCities();
    assertEquals(List.of(CityData.available("paris", "EUR", THREE_DAYS)), result);
  }

  @Test
  void amendmentF_ac5_currencyFromMap_alsoForUnavailableCity() {
    RecordingSource source =
        new RecordingSource()
            .on(
                "paris",
                () -> {
                  throw new CityNotFoundException("no data for city: paris");
                });
    List<CityData> result = new ListCitiesService(source, Map.of("paris", "EUR")).listCities();
    assertEquals(List.of(CityData.unavailable("paris", "EUR", UnavailableReason.NO_DATA)), result);
  }

  @Test
  void amendmentF_ac3_emptyMap_emptyListSourceNeverRead() {
    assertEquals(List.of(), new ListCitiesService(MUST_NOT_READ, Map.of()).listCities());
  }

  @Test
  void amendmentF_ac2_citiesAfterBadOnes_stillLoadedEachExactlyOnce() {
    RecordingSource source =
        new RecordingSource()
            .on(
                "amsterdam",
                () -> {
                  throw new TemperatureDataException("bad file");
                })
            .on(
                "berlin",
                () -> {
                  throw new CityNotFoundException("no data for city: berlin");
                })
            .on("cardiff", () -> DailyTemps.of(List.of()))
            .on("london", ListCitiesServiceTest::threeDays);
    Map<String, String> currencies =
        Map.of("london", "GBP", "cardiff", "GBP", "berlin", "GBP", "amsterdam", "GBP");
    List<CityData> result = new ListCitiesService(source, currencies).listCities();
    assertEquals(
        List.of(
            CityData.unavailable("amsterdam", "GBP", UnavailableReason.DATA_ERROR),
            CityData.unavailable("berlin", "GBP", UnavailableReason.NO_DATA),
            CityData.unavailable("cardiff", "GBP", UnavailableReason.DATA_ERROR),
            CityData.available("london", "GBP", THREE_DAYS)),
        result);
    assertEquals(List.of("amsterdam", "berlin", "cardiff", "london"), source.loads);
  }
}
