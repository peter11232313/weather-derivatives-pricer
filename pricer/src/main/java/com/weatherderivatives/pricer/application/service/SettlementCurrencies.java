package com.weatherderivatives.pricer.application.service;

import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * The configured settlement currency per city (spec 006 amendment C), shared by the application
 * services so {@code POST /price} and {@code POST /backtest} reject an unconfigured city with the
 * same message, before any data are read.
 */
final class SettlementCurrencies {

  private final Map<String, String> byCity;

  /**
   * Creates the lookup.
   *
   * @param byCity settlement currency per configured city
   * @throws NullPointerException if {@code byCity} is null
   */
  SettlementCurrencies(Map<String, String> byCity) {
    this.byCity = Map.copyOf(Objects.requireNonNull(byCity, "settlementCurrencyByCity"));
  }

  /**
   * The configured cities, sorted by name.
   *
   * @return an immutable sorted list; empty when none is configured
   */
  List<String> cities() {
    return List.copyOf(new TreeSet<>(byCity.keySet()));
  }

  /**
   * Returns the city's settlement currency.
   *
   * @param city city name
   * @return the currency
   * @throws CityNotFoundException if the city is not configured (names it and the configured
   *     cities)
   */
  String currencyOf(String city) {
    String currency = byCity.get(city);
    if (currency == null) {
      throw new CityNotFoundException(
          "no settlement currency configured for city: "
              + city
              + "; configured cities: "
              + (byCity.isEmpty() ? "(none)" : String.join(", ", new TreeSet<>(byCity.keySet()))));
    }
    return currency;
  }
}
