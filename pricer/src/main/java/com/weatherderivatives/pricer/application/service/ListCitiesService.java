package com.weatherderivatives.pricer.application.service;

import com.weatherderivatives.pricer.application.port.in.CityData;
import com.weatherderivatives.pricer.application.port.in.CityData.DataRange;
import com.weatherderivatives.pricer.application.port.in.CityData.UnavailableReason;
import com.weatherderivatives.pricer.application.port.in.ListCitiesUseCase;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements {@link ListCitiesUseCase} (spec 006 amendment F): loads each configured city through
 * the {@link TemperatureSource} port, in name order, and reports its data range or why it has none.
 * One bad city does not fail the list: a missing file or invalid name is {@link
 * UnavailableReason#NO_DATA}; a file failing the loader's checks, or with no rows, is {@link
 * UnavailableReason#DATA_ERROR}. Exception messages are never read, so no internal detail reaches
 * the result. Any other exception propagates.
 *
 * <p>Plain Java: wired as a bean in {@code config} so the application layer has no Spring (ADR
 * 0006). Every call loads every configured file; fine for a handful of cities.
 */
public final class ListCitiesService implements ListCitiesUseCase {

  private final TemperatureSource source;
  private final SettlementCurrencies settlementCurrencies;

  /**
   * Creates the service.
   *
   * @param source where temperatures come from
   * @param settlementCurrencyByCity settlement currency per configured city; it decides which
   *     cities are listed (spec 006 amendment C)
   * @throws NullPointerException if an argument is null (names it)
   */
  public ListCitiesService(TemperatureSource source, Map<String, String> settlementCurrencyByCity) {
    this.source = Objects.requireNonNull(source, "source");
    this.settlementCurrencies = new SettlementCurrencies(settlementCurrencyByCity);
  }

  @Override
  public List<CityData> listCities() {
    List<String> cities = settlementCurrencies.cities();
    List<CityData> result = new ArrayList<>(cities.size());
    for (String city : cities) {
      result.add(city(city, settlementCurrencies.currencyOf(city)));
    }
    return List.copyOf(result);
  }

  private CityData city(String city, String currency) {
    DailyTemps temps;
    try {
      temps = source.load(city);
    } catch (CityNotFoundException e) {
      return CityData.unavailable(city, currency, UnavailableReason.NO_DATA);
    } catch (TemperatureDataException e) {
      return CityData.unavailable(city, currency, UnavailableReason.DATA_ERROR);
    }
    // A zero-row file loads as an empty series (amendment F planner finding): data_error, checked
    // here rather than through firstDay()'s NoSuchElementException.
    if (temps.size() == 0) {
      return CityData.unavailable(city, currency, UnavailableReason.DATA_ERROR);
    }
    return CityData.available(
        city, currency, new DataRange(temps.firstDay(), temps.lastDay(), temps.size()));
  }
}
