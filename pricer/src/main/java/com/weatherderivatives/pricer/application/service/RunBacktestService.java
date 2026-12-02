package com.weatherderivatives.pricer.application.service;

import com.weatherderivatives.pricer.application.port.in.RunBacktestCommand;
import com.weatherderivatives.pricer.application.port.in.RunBacktestCommand.OuOptions;
import com.weatherderivatives.pricer.application.port.in.RunBacktestResult;
import com.weatherderivatives.pricer.application.port.in.RunBacktestUseCase;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import com.weatherderivatives.pricer.domain.backtest.OuSettings;
import com.weatherderivatives.pricer.domain.backtest.WalkForwardBacktest;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.DateTimeException;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Implements {@link RunBacktestUseCase} (spec 006 amendment E): {@link WalkForwardBacktest#run} on
 * the city's data, with no maths of its own. Every check that needs no data runs before the load,
 * in the order the port documents.
 *
 * <p>Plain Java: wired as a bean in {@code config} so the application layer has no Spring (ADR
 * 0006).
 */
public final class RunBacktestService implements RunBacktestUseCase {

  private final TemperatureSource source;
  private final SettlementCurrencies settlementCurrencies;

  /**
   * Creates the service.
   *
   * @param source where temperatures come from
   * @param settlementCurrencyByCity settlement currency per configured city; it decides which
   *     cities are backtested (spec 006 amendment C)
   * @throws NullPointerException if an argument is null (names it)
   */
  public RunBacktestService(
      TemperatureSource source, Map<String, String> settlementCurrencyByCity) {
    this.source = Objects.requireNonNull(source, "source");
    this.settlementCurrencies = new SettlementCurrencies(settlementCurrencyByCity);
  }

  @Override
  public RunBacktestResult run(RunBacktestCommand command) {
    Objects.requireNonNull(command, "command");
    int first = command.firstSeasonYear();
    int firstTarget = command.firstTargetSeasonYear();
    int lastTarget = command.lastTargetSeasonYear();
    clientErrors(() -> {
      WalkForwardBacktest.checkArguments(command.contract(), first, firstTarget, lastTarget);
      return null;
    });
    OuSettings ou =
        command.ou().isPresent()
            ? ouSettings(command.ou().get(), first, firstTarget, lastTarget)
            : null;
    String currency = settlementCurrencies.currencyOf(command.city());
    DailyTemps temps = source.load(command.city());
    BacktestResult result =
        clientErrors(() ->
            WalkForwardBacktest.run(command.contract(), temps, first, firstTarget, lastTarget, ou));
    return new RunBacktestResult(command.city(), currency, result);
  }

  /**
   * Checks the OU options before the city is checked or any data are read, in order: seed, paths,
   * the path budget, the fit years.
   */
  private static OuSettings ouSettings(OuOptions ou, int first, int firstTarget, int lastTarget) {
    if (ou.seed().isEmpty()) {
      throw new InvalidRequestException("missing required field: ou.seed");
    }
    int paths = ou.paths().isPresent() ? ou.paths().getAsInt() : DEFAULT_BACKTEST_OU_PATHS;
    if (paths < MIN_BACKTEST_OU_PATHS || paths > MAX_BACKTEST_OU_PATHS) {
      throw new InvalidRequestException(
          "ou.paths must be between "
              + MIN_BACKTEST_OU_PATHS
              + " and "
              + MAX_BACKTEST_OU_PATHS
              + ", got "
              + paths
              + " (one path has no standard error)");
    }
    long targets = (long) lastTarget - firstTarget + 1;
    long pathTargets = paths * targets;
    if (pathTargets > MAX_BACKTEST_PATH_TARGETS) {
      throw new InvalidRequestException(
          "ou.paths * target seasons must be at most "
              + MAX_BACKTEST_PATH_TARGETS
              + ", got "
              + paths
              + " * "
              + targets
              + " = "
              + pathTargets
              + " (targets "
              + firstTarget
              + ".."
              + lastTarget
              + "); lower ou.paths or the target range");
    }
    // The last target is fitted on the calendar years first..lastTarget - 1.
    long years = (long) lastTarget - first;
    if (years > MAX_BACKTEST_OU_FIT_YEARS) {
      throw new InvalidRequestException(
          "ou fit window firstSeasonYear..lastTargetSeasonYear - 1 ("
              + first
              + ".."
              + ((long) lastTarget - 1)
              + ") spans "
              + years
              + " calendar years; at most "
              + MAX_BACKTEST_OU_FIT_YEARS
              + " allowed");
    }
    return new OuSettings(paths, ou.seed().getAsLong());
  }

  /**
   * Runs a library call, turning its argument errors (target range, a season year outside the
   * calendar) into {@link InvalidRequestException}. Data errors ({@code TemperatureDataException})
   * pass through unchanged.
   */
  private static <T> T clientErrors(Supplier<T> call) {
    try {
      return call.get();
    } catch (IllegalArgumentException | DateTimeException e) {
      throw new InvalidRequestException(e.getMessage(), e);
    }
  }
}
