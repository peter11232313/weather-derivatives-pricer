package com.weatherderivatives.pricer.application.port.out;

import com.weatherderivatives.pricer.domain.index.DailyTemps;

/**
 * Loads a city's daily temperatures: the use case's only route to data (outbound port, spec 009b;
 * replaceable in tests). Implementations report their own failures in domain terms (OUT6).
 */
@FunctionalInterface
public interface TemperatureSource {

  /**
   * Loads a city.
   *
   * @param city city name
   * @return the city's daily temperatures
   * @throws com.weatherderivatives.pricer.domain.exception.CityNotFoundException if the name is
   *     invalid or the city has no data; the message is {@code no data for city: <city>}
   * @throws com.weatherderivatives.pricer.domain.exception.TemperatureDataException if the data
   *     cannot be read or are invalid (the message names the date, column or file)
   */
  DailyTemps load(String city);
}
