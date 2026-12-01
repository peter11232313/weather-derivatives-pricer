package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The result of {@link WalkForwardBacktest#run}: its inputs, every target and a summary per method.
 *
 * @param contract the contract terms
 * @param firstSeasonYear first training season of every target
 * @param firstTargetSeasonYear first target season
 * @param lastTargetSeasonYear last target season
 * @param ou the OU settings, or empty if OU was not run
 * @param targets one outcome per target season, in ascending order (unmodifiable copy)
 * @param summaries one summary per method that ran, in {@link Method} order (unmodifiable copy)
 */
public record BacktestResult(
    HddContract contract,
    int firstSeasonYear,
    int firstTargetSeasonYear,
    int lastTargetSeasonYear,
    Optional<OuSettings> ou,
    List<TargetOutcome> targets,
    Map<Method, MethodSummary> summaries) {

  /**
   * Copies the lists and maps.
   *
   * @throws NullPointerException if any reference argument is null (names it)
   */
  public BacktestResult {
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(ou, "ou");
    targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
    Map<Method, MethodSummary> copy = new EnumMap<>(Method.class);
    copy.putAll(Objects.requireNonNull(summaries, "summaries"));
    summaries = Collections.unmodifiableMap(copy);
  }
}
