package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.RunBacktestCommand;
import com.weatherderivatives.pricer.application.port.in.RunBacktestResult;
import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import com.weatherderivatives.pricer.domain.backtest.Forecast;
import com.weatherderivatives.pricer.domain.backtest.Method;
import com.weatherderivatives.pricer.domain.backtest.MethodSummary;
import com.weatherderivatives.pricer.domain.backtest.TargetOutcome;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Maps {@code POST /backtest}'s web types to the use case's and back (spec 006 amendment E). In:
 * the request's format checks in {@code POST /price}'s order (body, contract terms, then the season
 * years). Out: the response DTOs, methods in {@link Method} order.
 */
final class BacktestWebMapper {

  private BacktestWebMapper() {}

  /**
   * Builds the command, checking the request's format first.
   *
   * @param request the JSON request, or null when the body is missing
   * @return the command
   * @throws InvalidRequestException if the body or a required field is missing (names the field),
   *     or a contract term is invalid (the library's message names the field)
   */
  static RunBacktestCommand toCommand(BacktestRequest request) {
    if (request == null) {
      throw new InvalidRequestException("request body is missing");
    }
    HddContract contract = ContractTermsMapper.contract(request);
    int first = ContractTermsMapper.required(request.firstSeasonYear(), "firstSeasonYear");
    int firstTarget =
        ContractTermsMapper.required(request.firstTargetSeasonYear(), "firstTargetSeasonYear");
    int lastTarget =
        ContractTermsMapper.required(request.lastTargetSeasonYear(), "lastTargetSeasonYear");
    Optional<RunBacktestCommand.OuOptions> ou =
        request.ou() == null ? Optional.empty() : Optional.of(ouOptions(request.ou()));
    return new RunBacktestCommand(request.city(), contract, first, firstTarget, lastTarget, ou);
  }

  /**
   * Builds the response.
   *
   * @param result the use case's result
   * @return the JSON response
   */
  static BacktestResponse toResponse(RunBacktestResult result) {
    BacktestResult b = result.backtest();
    List<MethodSummaryDto> summaries = new ArrayList<>(b.summaries().size());
    for (Map.Entry<Method, MethodSummary> e : b.summaries().entrySet()) {
      summaries.add(summary(e.getKey(), e.getValue()));
    }
    List<TargetOutcomeDto> targets = new ArrayList<>(b.targets().size());
    for (TargetOutcome t : b.targets()) {
      targets.add(target(t));
    }
    return new BacktestResponse(
        result.city(),
        result.currency(),
        b.firstSeasonYear(),
        b.firstTargetSeasonYear(),
        b.lastTargetSeasonYear(),
        b.ou().map(o -> new BacktestOuDto(o.paths(), o.seed())).orElse(null),
        List.copyOf(summaries),
        List.copyOf(targets));
  }

  private static RunBacktestCommand.OuOptions ouOptions(BacktestOuRequest ou) {
    return new RunBacktestCommand.OuOptions(
        ou.paths() == null ? OptionalInt.empty() : OptionalInt.of(ou.paths()),
        ou.seed() == null ? OptionalLong.empty() : OptionalLong.of(ou.seed()));
  }

  private static MethodSummaryDto summary(Method method, MethodSummary s) {
    return new MethodSummaryDto(
        method.name(),
        s.targetCount(),
        s.payoffBiasGbp(),
        boxed(s.payoffBiasStdErrorGbp()),
        s.payoffRmseGbp(),
        s.indexBiasHddDegC(),
        boxed(s.indexBiasStdErrorHddDegC()),
        s.insideCount(),
        s.coverage90(),
        s.meanCrpsHddDegC(),
        s.pairedCrpsDiffHddDegC(),
        boxed(s.pairedCrpsDiffStdErrorHddDegC()));
  }

  private static TargetOutcomeDto target(TargetOutcome t) {
    List<ForecastDto> forecasts = new ArrayList<>(t.forecasts().size());
    for (Map.Entry<Method, Forecast> e : t.forecasts().entrySet()) {
      Forecast f = e.getValue();
      forecasts.add(
          new ForecastDto(
              e.getKey().name(),
              f.expectedPayoffGbp(),
              f.meanIndexHddDegC(),
              f.sdIndexHddDegC(),
              f.indexQ05HddDegC(),
              f.indexQ95HddDegC(),
              f.crpsHddDegC(),
              f.inside90()));
    }
    return new TargetOutcomeDto(
        t.seasonYear(), t.realisedIndexHddDegC(), t.realisedPayoffGbp(), List.copyOf(forecasts));
  }

  private static Double boxed(OptionalDouble value) {
    return value.isPresent() ? value.getAsDouble() : null;
  }
}
