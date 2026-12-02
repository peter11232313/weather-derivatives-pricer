package com.weatherderivatives.pricer.application.port.in;

/**
 * Prices an HDD contract with every method that applies (spec 006, decision 2): burn and normal,
 * plus detrended results when a target season is given and the OU simulation price when OU options
 * are given. The inbound port of the pricer (ADR 0006, spec 009b).
 */
public interface PriceContractUseCase {

  /** OU paths used when the command gives none (spec 007 decision 2). */
  int DEFAULT_OU_PATHS = 100_000;

  /** Fewest OU paths accepted: one path has no standard error (spec 006 amendment D). */
  int MIN_OU_PATHS = 2;

  /** Most OU paths accepted, which bounds the request time (spec 006 amendment D). */
  int MAX_OU_PATHS = 200_000;

  /** Longest OU fit window, in calendar years, accepted with OU options (amendment D). */
  int MAX_OU_FIT_YEARS = 100;

  /**
   * Prices a contract.
   *
   * @param command what to price
   * @return the prices
   * @throws com.weatherderivatives.pricer.domain.exception.InvalidRequestException if the target
   *     season lies inside the season window (look-ahead), the OU options are invalid (no target,
   *     no seed, paths outside {@value #MIN_OU_PATHS}..{@value #MAX_OU_PATHS}, or a fit window over
   *     {@value #MAX_OU_FIT_YEARS} years), or a library call rejects an argument
   * @throws com.weatherderivatives.pricer.domain.exception.CityNotFoundException if the city has no
   *     settlement currency configured or no data
   * @throws com.weatherderivatives.pricer.domain.exception.TemperatureDataException if the data are
   *     invalid, a season has a missing day, or the OU fit window has too few days
   */
  PriceContractResult price(PriceContractCommand command);
}
