package com.weatherderivatives.pricer.application.port.in;

import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import java.util.Objects;

/**
 * Output of {@link RunBacktestUseCase}, in domain types (no web DTOs).
 *
 * @param city the backtested city
 * @param currency the city's settlement currency
 * @param backtest the walk-forward backtest result (spec 008)
 */
public record RunBacktestResult(String city, String currency, BacktestResult backtest) {

  /**
   * Checks for nulls.
   *
   * @throws NullPointerException if a component is null (names it)
   */
  public RunBacktestResult {
    Objects.requireNonNull(city, "city");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(backtest, "backtest");
  }
}
