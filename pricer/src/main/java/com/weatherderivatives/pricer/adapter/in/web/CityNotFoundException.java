package com.weatherderivatives.pricer.adapter.in.web;

/** No data for the requested city (invalid name or missing file); mapped to 404. */
public final class CityNotFoundException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message names the city
   * @param cause the loader's exception
   */
  public CityNotFoundException(String message, Throwable cause) {
    super(message, cause);
  }

  /**
   * Creates the exception for a city that is not configured (spec 006 amendment C).
   *
   * @param message names the city and the configured cities
   */
  public CityNotFoundException(String message) {
    super(message);
  }
}
