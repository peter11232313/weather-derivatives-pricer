package com.weatherderivatives.pricer.application.service;

import com.weatherderivatives.pricer.application.port.in.PriceContractCommand;
import com.weatherderivatives.pricer.application.port.in.PriceContractCommand.OuOptions;
import com.weatherderivatives.pricer.application.port.in.PriceContractResult;
import com.weatherderivatives.pricer.application.port.in.PriceContractUseCase;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnResult;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.LookAheadGuard;
import com.weatherderivatives.pricer.domain.pricing.OuFitWindow;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuVarianceRatio;
import java.time.DateTimeException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * Implements {@link PriceContractUseCase} (spec 006; hexagonal since spec 009b). No pricing maths
 * lives here: every number comes from {@link IndexDistributionAnalysis} (which carries the burn),
 * with a target season {@link DetrendedBurnAnalysis}, and with OU options {@link OuModelFit} and
 * {@link OuSimulation}.
 *
 * <p>Order of checks (spec 006 and its amendments; the caller has already checked the request's
 * format): look-ahead ({@link LookAheadGuard}); the OU options (target, seed, paths, fit years);
 * the city's settlement currency, before any data are read; the load; then the library runs, whose
 * argument errors become {@link InvalidRequestException}.
 *
 * <p>Plain Java: wired as a bean in {@code config} so the application layer has no Spring (ADR
 * 0006).
 */
public final class PriceContractService implements PriceContractUseCase {

  private final TemperatureSource source;
  private final Map<String, String> settlementCurrencyByCity;

  /**
   * Creates the service.
   *
   * @param source where temperatures come from
   * @param settlementCurrencyByCity settlement currency per configured city; it decides which
   *     cities are priced (spec 006 amendment C)
   * @throws NullPointerException if an argument is null (names it)
   */
  public PriceContractService(
      TemperatureSource source, Map<String, String> settlementCurrencyByCity) {
    this.source = Objects.requireNonNull(source, "source");
    this.settlementCurrencyByCity =
        Map.copyOf(Objects.requireNonNull(settlementCurrencyByCity, "settlementCurrencyByCity"));
  }

  @Override
  public PriceContractResult price(PriceContractCommand command) {
    Objects.requireNonNull(command, "command");
    HddContract contract = command.contract();
    int first = command.firstSeasonYear();
    int last = command.lastSeasonYear();
    LookAheadGuard.reject(command.targetSeasonYear(), first, last);
    rejectInvalidOu(command, first, last);
    String currency = settlementCurrency(command.city());
    DailyTemps temps = source.load(command.city());

    IndexDistributionResult plain =
        clientErrors(() -> IndexDistributionAnalysis.run(contract, temps, first, last));
    Optional<PriceContractResult.Detrended> detrended = Optional.empty();
    Optional<PriceContractResult.Ou> ou = Optional.empty();
    if (command.targetSeasonYear().isPresent()) {
      int target = command.targetSeasonYear().getAsInt();
      IndexDistributionResult normal =
          clientErrors(
              () -> IndexDistributionAnalysis.runDetrended(contract, temps, first, last, target));
      DetrendedBurnResult burn =
          clientErrors(() -> DetrendedBurnAnalysis.run(contract, temps, first, last, target));
      detrended = Optional.of(new PriceContractResult.Detrended(burn, normal));
      if (command.ou().isPresent()) {
        ou =
            Optional.of(
                ou(
                    contract,
                    temps,
                    first,
                    last,
                    target,
                    command.ou().get(),
                    normal.sdIndexHddDegC()));
      }
    }
    return new PriceContractResult(command.city(), currency, plain, detrended, ou);
  }

  /**
   * Fits the daily OU model on {@link OuFitWindow} and prices the target season (spec 006 amendment
   * D). Too few days or residuals in the window is a data problem; the command itself was checked
   * before the load.
   */
  private static PriceContractResult.Ou ou(
      HddContract contract,
      DailyTemps temps,
      int first,
      int last,
      int target,
      OuOptions options,
      double historicalSdIndexHddDegC) {
    // first, last and target already passed the library runs above, so these dates exist and
    // first <= last; a trimmed start is at most first-12-01 (a season starts in its season year
    // and spans at most 12 months), so OuFitWindow.of cannot throw here (quant review, 009b).
    OuFitWindow window = OuFitWindow.of(contract, first, last, target);
    OuModel model;
    try {
      model = OuModelFit.fit(temps, window.firstDay(), window.lastDay());
    } catch (IllegalArgumentException e) {
      throw new TemperatureDataException(e.getMessage(), e);
    }
    int paths = ouPaths(options);
    long seed = options.seed().getAsLong();
    OuSimulationResult r =
        clientErrors(() -> OuSimulation.price(model, contract, target, paths, seed));
    Double ratio = OuVarianceRatio.ratio(r.sdIndexHddDegC(), historicalSdIndexHddDegC);
    return new PriceContractResult.Ou(
        model,
        r,
        ratio == null ? OptionalDouble.empty() : OptionalDouble.of(ratio),
        OuVarianceRatio.withinBand(ratio));
  }

  /**
   * Rejects invalid OU options before the city is checked or any data are read (spec 006 amendment
   * D): they need a target season, a seed, paths in {@value #MIN_OU_PATHS}..{@value #MAX_OU_PATHS},
   * and a fit window of at most {@value #MAX_OU_FIT_YEARS} calendar years. With {@code first >
   * last} the window is empty and the library reports the range after the load.
   */
  private static void rejectInvalidOu(PriceContractCommand command, int first, int last) {
    if (command.ou().isEmpty()) {
      return;
    }
    OuOptions ou = command.ou().get();
    if (command.targetSeasonYear().isEmpty()) {
      throw new InvalidRequestException(
          "ou requires targetSeasonYear: the OU simulation prices a target season");
    }
    if (ou.seed().isEmpty()) {
      throw new InvalidRequestException("missing required field: ou.seed");
    }
    int paths = ouPaths(ou);
    if (paths < MIN_OU_PATHS || paths > MAX_OU_PATHS) {
      throw new InvalidRequestException(
          "ou.paths must be between "
              + MIN_OU_PATHS
              + " and "
              + MAX_OU_PATHS
              + ", got "
              + paths
              + " (one path has no standard error)");
    }
    long years = (long) last - first + 1;
    if (years > MAX_OU_FIT_YEARS) {
      throw new InvalidRequestException(
          "ou fit window firstSeasonYear..lastSeasonYear ("
              + first
              + ".."
              + last
              + ") spans "
              + years
              + " calendar years; at most "
              + MAX_OU_FIT_YEARS
              + " allowed");
    }
  }

  private static int ouPaths(OuOptions ou) {
    return ou.paths().isPresent() ? ou.paths().getAsInt() : DEFAULT_OU_PATHS;
  }

  /**
   * Runs a library call, turning its argument errors (invalid term, season range, a season year
   * outside the calendar) into {@link InvalidRequestException}. Only these calls are wrapped, so an
   * {@code IllegalArgumentException} from anywhere else stays an unexpected error.
   */
  private static <T> T clientErrors(Supplier<T> call) {
    try {
      return call.get();
    } catch (IllegalArgumentException | DateTimeException e) {
      throw new InvalidRequestException(e.getMessage(), e);
    }
  }

  /**
   * Returns the city's settlement currency, or rejects a city that is not configured, without
   * reading any data (spec 006 amendment C).
   */
  private String settlementCurrency(String city) {
    String currency = settlementCurrencyByCity.get(city);
    if (currency == null) {
      throw new CityNotFoundException(
          "no settlement currency configured for city: "
              + city
              + "; configured cities: "
              + (settlementCurrencyByCity.isEmpty()
                  ? "(none)"
                  : String.join(", ", new TreeSet<>(settlementCurrencyByCity.keySet()))));
    }
    return currency;
  }
}
