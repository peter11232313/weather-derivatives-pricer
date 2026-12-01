package com.weatherderivatives.pricer.domain.backtest;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One target season of a backtest: what happened and what each method forecast.
 *
 * @param seasonYear the target season (year of its first accrual day)
 * @param realisedIndexHddDegC the realised settlement index, °C·day
 * @param realisedPayoffGbp the realised payoff, GBP
 * @param forecasts each method's forecast; stored as an unmodifiable copy in {@link Method} order
 */
public record TargetOutcome(
    int seasonYear,
    double realisedIndexHddDegC,
    double realisedPayoffGbp,
    Map<Method, Forecast> forecasts) {

  /**
   * Copies the forecasts.
   *
   * @throws NullPointerException if {@code forecasts}, a key or a value is null (names it)
   */
  public TargetOutcome {
    Objects.requireNonNull(forecasts, "forecasts");
    Map<Method, Forecast> copy = new EnumMap<>(Method.class);
    for (Map.Entry<Method, Forecast> e : forecasts.entrySet()) {
      Method m = Objects.requireNonNull(e.getKey(), "forecasts key");
      copy.put(m, Objects.requireNonNull(e.getValue(), "forecasts value for " + m));
    }
    forecasts = Collections.unmodifiableMap(copy);
  }

  /**
   * Returns a method's forecast.
   *
   * @param method the method
   * @return its forecast, or empty if it did not run (OU when the backtest ran without it)
   */
  public Optional<Forecast> forecast(Method method) {
    return Optional.ofNullable(forecasts.get(method));
  }

  /**
   * Returns predicted expected payoff − realised payoff.
   *
   * @param method the method
   * @return the payoff error, GBP
   * @throws IllegalArgumentException if the method has no forecast for this target
   */
  public double payoffErrorGbp(Method method) {
    return required(method).expectedPayoffGbp() - realisedPayoffGbp;
  }

  /**
   * Returns predicted mean index − realised index.
   *
   * @param method the method
   * @return the index error, °C·day
   * @throws IllegalArgumentException if the method has no forecast for this target
   */
  public double indexErrorHddDegC(Method method) {
    return required(method).meanIndexHddDegC() - realisedIndexHddDegC;
  }

  Forecast required(Method method) {
    Forecast f = forecasts.get(method);
    if (f == null) {
      throw new IllegalArgumentException(
          "no " + method + " forecast for target season " + seasonYear);
    }
    return f;
  }
}
