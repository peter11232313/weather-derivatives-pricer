package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.PriceContractCommand;
import com.weatherderivatives.pricer.application.port.in.PriceContractResult;
import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.index.HddIndex;
import com.weatherderivatives.pricer.domain.pricing.BurnResult;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnResult;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitDiagnostics;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.SeasonOutcome;
import com.weatherderivatives.pricer.domain.pricing.SeasonTrend;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Maps the web types to the use case's and back (spec 009b; MAP1). In: the request body's format
 * checks (body present, required fields, contract terms) in the order spec 006 fixes, before any
 * rule of the use case. Out: the response DTOs, field for field as before.
 */
final class PriceWebMapper {

  private PriceWebMapper() {}

  /**
   * Builds the command, checking the request's format first.
   *
   * @param request the JSON request, or null when the body is missing
   * @return the command
   * @throws InvalidRequestException if the body or a required field is missing (names the field),
   *     or a contract term is invalid (the library's message names the field)
   */
  static PriceContractCommand toCommand(PriceRequest request) {
    if (request == null) {
      throw new InvalidRequestException("request body is missing");
    }
    HddContract contract = contract(request);
    int first = required(request.firstSeasonYear(), "firstSeasonYear");
    int last = required(request.lastSeasonYear(), "lastSeasonYear");
    OptionalInt target =
        request.targetSeasonYear() == null
            ? OptionalInt.empty()
            : OptionalInt.of(request.targetSeasonYear());
    Optional<PriceContractCommand.OuOptions> ou =
        request.ou() == null ? Optional.empty() : Optional.of(ouOptions(request.ou()));
    return new PriceContractCommand(request.city(), contract, first, last, target, ou);
  }

  /**
   * Builds the response.
   *
   * @param result the use case's result
   * @return the JSON response
   * @throws IllegalStateException if the detrended seasons are not in the burn's order
   */
  static PriceResponse toResponse(PriceContractResult result) {
    IndexDistributionResult plain = result.plain();
    return new PriceResponse(
        result.city(),
        result.currency(),
        seasons(plain.burn()),
        burn(plain.burn()),
        normal(plain),
        result.detrended().map(d -> detrended(d.burn(), d.normal())).orElse(null),
        result.ou().map(PriceWebMapper::ou).orElse(null));
  }

  private static PriceContractCommand.OuOptions ouOptions(OuRequest ou) {
    return new PriceContractCommand.OuOptions(
        ou.paths() == null ? OptionalInt.empty() : OptionalInt.of(ou.paths()),
        ou.seed() == null ? OptionalLong.empty() : OptionalLong.of(ou.seed()));
  }

  private static HddContract contract(PriceRequest r) {
    required(r.city(), "city");
    ContractType type = required(r.type(), "type");
    YearMonth firstMonth = required(r.firstMonth(), "firstMonth");
    YearMonth lastMonth = required(r.lastMonth(), "lastMonth");
    double strike = required(r.strikeHddDegC(), "strikeHddDegC");
    double tick = required(r.tickGbpPerDegC(), "tickGbpPerDegC");
    try {
      return new HddContract(
          type,
          firstMonth,
          lastMonth,
          r.baseC() == null ? HddIndex.DEFAULT_BASE_C : r.baseC(),
          strike,
          tick,
          r.capGbp() == null ? OptionalDouble.empty() : OptionalDouble.of(r.capGbp()),
          r.dailyHddDecimals() == null
              ? OptionalInt.empty()
              : OptionalInt.of(r.dailyHddDecimals()));
    } catch (IllegalArgumentException | DateTimeException e) {
      throw new InvalidRequestException(e.getMessage(), e);
    }
  }

  private static <T> T required(T value, String field) {
    if (value == null) {
      throw new InvalidRequestException("missing required field: " + field);
    }
    return value;
  }

  private static OuDto ou(PriceContractResult.Ou ou) {
    OuModel model = ou.model();
    OuSimulationResult r = ou.simulation();
    OuFitDiagnostics d = model.diagnostics();
    OuModelDto modelDto =
        new OuModelDto(
            model.seasonal().firstDay(),
            model.lastDay(),
            d.dayCount(),
            d.pairCount(),
            model.ar1Phi(),
            boxed(model.meanReversionPerDay()),
            model.seasonal().trendDegCPerYear(),
            List.copyOf(model.monthlySigmaC()),
            boxed(d.residualLag1Autocorrelation()));
    return new OuDto(
        r.targetSeasonYear(),
        r.paths(),
        r.seed(),
        r.accrualDays(),
        r.expectedPayoffGbp(),
        r.stdErrorGbp(),
        r.payoffStdDevGbp(),
        r.minPayoffGbp(),
        r.maxPayoffGbp(),
        r.meanIndexHddDegC(),
        r.sdIndexHddDegC(),
        r.indexQ05HddDegC(),
        r.indexQ50HddDegC(),
        r.indexQ95HddDegC(),
        modelDto,
        boxed(ou.varianceRatio()),
        ou.varianceRatioWithinBand());
  }

  private static List<SeasonDto> seasons(BurnResult burn) {
    return burn.seasons().stream()
        .map(s -> new SeasonDto(s.seasonYear(), s.indexHddDegC(), s.payoffGbp()))
        .toList();
  }

  private static BurnDto burn(BurnResult b) {
    return new BurnDto(
        b.burnPriceGbp(),
        b.burnPriceStdErrorGbp(),
        b.payoffStdDevGbp(),
        b.minPayoffGbp(),
        b.maxPayoffGbp(),
        b.meanIndexHddDegC());
  }

  private static NormalDto normal(IndexDistributionResult r) {
    return new NormalDto(
        r.expectedPayoffGbp(),
        r.meanIndexHddDegC(),
        r.sdIndexHddDegC(),
        r.seasonCount(),
        boxed(r.indexSkewness()));
  }

  private static Double boxed(OptionalDouble value) {
    return value.isPresent() ? value.getAsDouble() : null;
  }

  private static DetrendedDto detrended(DetrendedBurnResult burn, IndexDistributionResult normal) {
    List<SeasonOutcome> outcomes = burn.burn().seasons();
    List<SeasonTrend> trends = burn.seasons();
    List<DetrendedSeasonDto> seasons = new ArrayList<>(outcomes.size());
    for (int i = 0; i < outcomes.size(); i++) {
      SeasonOutcome o = outcomes.get(i);
      SeasonTrend t = trends.get(i);
      if (o.seasonYear() != t.seasonYear()) {
        throw new IllegalStateException("season order mismatch at index " + i);
      }
      seasons.add(
          new DetrendedSeasonDto(
              o.seasonYear(), o.indexHddDegC(), o.payoffGbp(), t.seasonMeanTempC(), t.shiftDegC()));
    }
    return new DetrendedDto(
        burn.targetSeasonYear(),
        burn.slopeDegCPerYear(),
        burn.slopeStdErrDegCPerYear(),
        boxed(burn.slopeTStat()),
        burn.slopeSignificant(),
        List.copyOf(seasons),
        burn(burn.burn()),
        normal(normal));
  }
}
