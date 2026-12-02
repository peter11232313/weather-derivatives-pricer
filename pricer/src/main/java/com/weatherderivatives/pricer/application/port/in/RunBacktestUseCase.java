package com.weatherderivatives.pricer.application.port.in;

import com.weatherderivatives.pricer.domain.backtest.OuSettings;

/**
 * Runs the spec 008 walk-forward backtest of the five pricing methods for a city (spec 006
 * amendment E). The inbound port behind {@code POST /backtest}.
 *
 * <p>Order of checks (the caller has already checked the request's format): the target range
 * ({@code WalkForwardBacktest.checkArguments}, the library's messages); the OU options (seed,
 * paths, the path budget, the fit years); the city's settlement currency, before any data are read;
 * the load; the run.
 */
public interface RunBacktestUseCase {

  /** OU paths per target when the command gives none (spec 008 decision 3). */
  int DEFAULT_BACKTEST_OU_PATHS = OuSettings.DEFAULT_PATHS;

  /** Fewest OU paths per target, as {@code POST /price}. */
  int MIN_BACKTEST_OU_PATHS = PriceContractUseCase.MIN_OU_PATHS;

  /** Most OU paths per target, as {@code POST /price}. */
  int MAX_BACKTEST_OU_PATHS = PriceContractUseCase.MAX_OU_PATHS;

  /** Most OU paths times target seasons in one request, which bounds the request time. */
  int MAX_BACKTEST_PATH_TARGETS = 500_000;

  /** Longest OU fit window of the last target, in calendar years, as {@code POST /price}. */
  int MAX_BACKTEST_OU_FIT_YEARS = PriceContractUseCase.MAX_OU_FIT_YEARS;

  /**
   * Runs the backtest.
   *
   * @param command what to backtest
   * @return the per-target forecasts and the per-method summaries
   * @throws com.weatherderivatives.pricer.domain.exception.InvalidRequestException if the target
   *     range is invalid (first after last, fewer than 10 training seasons, a year outside the
   *     calendar), or the OU options are invalid (no seed, paths outside {@value
   *     #MIN_BACKTEST_OU_PATHS}..{@value #MAX_BACKTEST_OU_PATHS}, more than {@value
   *     #MAX_BACKTEST_PATH_TARGETS} paths times targets, or a fit window over {@value
   *     #MAX_BACKTEST_OU_FIT_YEARS} years)
   * @throws com.weatherderivatives.pricer.domain.exception.CityNotFoundException if the city has no
   *     settlement currency configured or no data
   * @throws com.weatherderivatives.pricer.domain.exception.TemperatureDataException if a training
   *     or target season has a missing day, or an OU fit window has too few days
   */
  RunBacktestResult run(RunBacktestCommand command);
}
