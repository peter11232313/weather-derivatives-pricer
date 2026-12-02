package com.weatherderivatives.pricer.adapter.out.file;

import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.nio.file.Path;

/**
 * {@link TemperatureSource} reading {@code <dataDir>/<city>.parquet} with {@link
 * ParquetTemperatureLoader} on every call, so a republished file is picked up without a restart
 * (spec 009b). It translates the loader's file errors into the port's domain errors (OUT6): an
 * invalid city name or a missing file is "no such city".
 */
public final class ParquetTemperatureSource implements TemperatureSource {

  private final ParquetTemperatureLoader loader;

  /**
   * Creates the source.
   *
   * @param dataDir folder holding the city files
   * @throws NullPointerException if {@code dataDir} is null
   */
  public ParquetTemperatureSource(Path dataDir) {
    this.loader = new ParquetTemperatureLoader(dataDir);
  }

  /**
   * Loads a city.
   *
   * @param city city name
   * @return the city's daily temperatures
   * @throws CityNotFoundException if the name is invalid or the file does not exist; the message is
   *     {@code no data for city: <city>} and the loader's exception is the cause
   * @throws com.weatherderivatives.pricer.domain.exception.TemperatureDataException if the file
   *     cannot be read or its data are invalid
   */
  @Override
  public DailyTemps load(String city) {
    try {
      return loader.load(city);
    } catch (IllegalArgumentException | CityFileNotFoundException e) {
      throw new CityNotFoundException("no data for city: " + city, e);
    }
  }
}
