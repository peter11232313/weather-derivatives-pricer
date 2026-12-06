package com.weatherderivatives.pricer.application.port.in;

import java.util.List;

/**
 * Lists the configured cities and the data each has (spec 006 amendment F). The inbound port behind
 * {@code GET /cities}.
 */
public interface ListCitiesUseCase {

  /**
   * Lists the cities.
   *
   * @return one entry per configured city, sorted by city name; empty when none is configured
   */
  List<CityData> listCities();
}
