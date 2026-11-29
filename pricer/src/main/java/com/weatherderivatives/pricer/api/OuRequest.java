package com.weatherderivatives.pricer.api;

/**
 * Optional {@code ou} object of a {@link PriceRequest}: asks for the daily seasonal
 * Ornstein–Uhlenbeck simulation price (spec 006 amendment D). Boxed types so a missing field is
 * detected, not read as 0.
 *
 * @param paths number of Monte Carlo paths in {@code 1..}{@value #MAX_API_PATHS}; null means
 *     {@value #DEFAULT_PATHS}
 * @param seed random seed (required: results must be reproducible)
 */
public record OuRequest(Integer paths, Long seed) {

  /** Paths run when {@code paths} is absent (spec 007 decision 2). */
  public static final int DEFAULT_PATHS = 100_000;

  /** Largest {@code paths} the API accepts, which bounds the request time (amendment D). */
  public static final int MAX_API_PATHS = 200_000;
}
