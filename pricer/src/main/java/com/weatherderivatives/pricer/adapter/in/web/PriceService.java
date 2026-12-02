package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.adapter.out.file.CityFileNotFoundException;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.config.PricerProperties;
import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.index.HddIndex;
import com.weatherderivatives.pricer.domain.pricing.BurnResult;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnAnalysis;
import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnResult;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionAnalysis;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuFitDiagnostics;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuModelFit;
import com.weatherderivatives.pricer.domain.pricing.OuSimulation;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuVarianceRatio;
import com.weatherderivatives.pricer.domain.pricing.SeasonOutcome;
import com.weatherderivatives.pricer.domain.pricing.SeasonTrend;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.TreeSet;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Maps a {@link PriceRequest} to library calls and the results back to a {@link PriceResponse}. No
 * pricing logic lives here: every number comes from {@link IndexDistributionAnalysis} (which
 * carries the burn), with a target season {@link DetrendedBurnAnalysis}, and with {@code ou} {@link
 * OuModelFit} and {@link OuSimulation}.
 */
@Service
public class PriceService {

  /** Longest fit window, in calendar years, accepted with {@code ou} (spec 006 amendment D). */
  static final int MAX_OU_FIT_YEARS = 100;

  private final TemperatureSource source;
  private final Map<String, String> settlementCurrency;

  /**
   * Creates the service.
   *
   * @param source where temperatures come from
   * @param properties pricer configuration; its settlement-currency map decides which cities are
   *     priced (spec 006 amendment C)
   */
  public PriceService(TemperatureSource source, PricerProperties properties) {
    this.source = source;
    this.settlementCurrency = properties.settlementCurrency();
  }

  /**
   * Prices a request with every method that applies (spec 006, decision 2).
   *
   * @param request the request
   * @return burn and normal prices, plus detrended results when a target season is given and the OU
   *     simulation price when {@code ou} is given
   * @throws InvalidRequestException if a required field is missing, or a contract term or the
   *     season range is invalid (the library's message names the field or the minimum), or {@code
   *     targetSeasonYear} lies inside {@code firstSeasonYear..lastSeasonYear} (look-ahead, spec 006
   *     amendment A; checked before the data are loaded), or the {@code ou} settings are invalid
   *     (spec 006 amendment D; checked right after the look-ahead guard)
   * @throws CityNotFoundException if the city has no settlement currency configured (checked after
   *     the look-ahead guard, before any data are read), or its name is invalid or it has no data
   *     file
   * @throws TemperatureDataException if the data are invalid, a season has a missing day, or the OU
   *     fit window has too few days or residuals (spec 006 amendment D)
   */
  public PriceResponse price(PriceRequest request) {
    if (request == null) {
      throw new InvalidRequestException("request body is missing");
    }
    HddContract contract = contract(request);
    int first = required(request.firstSeasonYear(), "firstSeasonYear");
    int last = required(request.lastSeasonYear(), "lastSeasonYear");
    rejectLookAhead(request.targetSeasonYear(), first, last);
    rejectInvalidOu(request, first, last);
    String currency = settlementCurrency(request.city());
    DailyTemps temps = load(request.city());

    IndexDistributionResult plain =
        clientErrors(() -> IndexDistributionAnalysis.run(contract, temps, first, last));
    DetrendedDto detrended = null;
    OuDto ou = null;
    if (request.targetSeasonYear() != null) {
      int target = request.targetSeasonYear();
      IndexDistributionResult normal =
          clientErrors(
              () -> IndexDistributionAnalysis.runDetrended(contract, temps, first, last, target));
      DetrendedBurnResult burn =
          clientErrors(() -> DetrendedBurnAnalysis.run(contract, temps, first, last, target));
      detrended = detrended(burn, normal);
      if (request.ou() != null) {
        ou = ou(contract, temps, first, last, target, request.ou(), normal.sdIndexHddDegC());
      }
    }
    return new PriceResponse(
        request.city(),
        currency,
        seasons(plain.burn()),
        burn(plain.burn()),
        normal(plain),
        detrended,
        ou);
  }

  /**
   * Fits the daily OU model on the calendar years {@code first..last} and prices the target season
   * (spec 006 amendment D). A hindcast season that ends inside that window (a season crossing the
   * year end, with target {@code first - 1}) would feed its own days into the fit, so the window
   * then starts the day after its accrual ends (review round 1). Too few days or residuals in the
   * window is a data problem (422); the request itself was checked before the load.
   */
  private static OuDto ou(
      HddContract contract,
      DailyTemps temps,
      int first,
      int last,
      int target,
      OuRequest settings,
      double historicalSdIndexHddDegC) {
    // first, last and target already passed the library runs above, so these dates exist
    LocalDate calendarFirstDay = LocalDate.of(first, 1, 1);
    LocalDate fitLastDay = LocalDate.of(last, 12, 31);
    LocalDate targetAccrualEnd = contract.forSeason(target).accrualEndInclusive();
    // After a trim the fit holds Apr-Dec of `first` once more than Jan-Mar; the harmonics are
    // fitted jointly with the trend, so the effect on the trend is second-order.
    LocalDate fitFirstDay =
        target < first && !targetAccrualEnd.isBefore(calendarFirstDay)
            ? targetAccrualEnd.plusDays(1)
            : calendarFirstDay;
    OuModel model;
    try {
      model = OuModelFit.fit(temps, fitFirstDay, fitLastDay);
    } catch (IllegalArgumentException e) {
      throw new TemperatureDataException(e.getMessage(), e);
    }
    int paths = ouPaths(settings);
    long seed = settings.seed();
    OuSimulationResult r =
        clientErrors(() -> OuSimulation.price(model, contract, target, paths, seed));
    Double ratio = OuVarianceRatio.ratio(r.sdIndexHddDegC(), historicalSdIndexHddDegC);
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
        ratio,
        OuVarianceRatio.withinBand(ratio));
  }

  /**
   * Rejects a target season inside the season window: it would feed both the trend fit and the
   * burn, so its own outcome would enter its price (spec 006 amendment A). A target after the
   * window is a walk-forward price; one before it is allowed but is a hindcast (the trend is fitted
   * on later seasons); with {@code first > last} the window is empty and the library reports the
   * range.
   */
  private static void rejectLookAhead(Integer targetSeasonYear, int first, int last) {
    if (targetSeasonYear == null) {
      return;
    }
    int target = targetSeasonYear;
    if (first <= target && target <= last) {
      throw new InvalidRequestException(
          "targetSeasonYear "
              + target
              + " is inside the season window firstSeasonYear..lastSeasonYear ("
              + first
              + ".."
              + last
              + "): look-ahead (the priced season would feed its own price); for a walk-forward"
              + " back-test use a year after "
              + last
              + " (e.g. "
              + (last + 1L)
              + "); a year before "
              + first
              + " is allowed but is a hindcast fitted on later seasons");
    }
  }

  /**
   * Rejects invalid {@code ou} settings before the city is checked or any data are read (spec 006
   * amendment D): {@code ou} needs a target season, a seed, {@code paths} in range, and a fit
   * window of at most {@value #MAX_OU_FIT_YEARS} calendar years. With {@code first > last} the
   * window is empty and the library reports the range after the load.
   */
  private static void rejectInvalidOu(PriceRequest request, int first, int last) {
    OuRequest ou = request.ou();
    if (ou == null) {
      return;
    }
    if (request.targetSeasonYear() == null) {
      throw new InvalidRequestException(
          "ou requires targetSeasonYear: the OU simulation prices a target season");
    }
    required(ou.seed(), "ou.seed");
    int paths = ouPaths(ou);
    if (paths < OuRequest.MIN_API_PATHS || paths > OuRequest.MAX_API_PATHS) {
      throw new InvalidRequestException(
          "ou.paths must be between "
              + OuRequest.MIN_API_PATHS
              + " and "
              + OuRequest.MAX_API_PATHS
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

  private static int ouPaths(OuRequest ou) {
    return ou.paths() == null ? OuRequest.DEFAULT_PATHS : ou.paths();
  }

  /**
   * Runs a library call, turning its argument errors (invalid term, season range, a season year
   * outside the calendar) into {@link InvalidRequestException}. Only these calls are wrapped, so an
   * {@code IllegalArgumentException} from anywhere else stays a 500.
   */
  private static <T> T clientErrors(Supplier<T> call) {
    try {
      return call.get();
    } catch (IllegalArgumentException | DateTimeException e) {
      throw new InvalidRequestException(e.getMessage(), e);
    }
  }

  private static HddContract contract(PriceRequest r) {
    required(r.city(), "city");
    ContractType type = required(r.type(), "type");
    YearMonth firstMonth = required(r.firstMonth(), "firstMonth");
    YearMonth lastMonth = required(r.lastMonth(), "lastMonth");
    double strike = required(r.strikeHddDegC(), "strikeHddDegC");
    double tick = required(r.tickGbpPerDegC(), "tickGbpPerDegC");
    return clientErrors(() ->
        new HddContract(
            type,
            firstMonth,
            lastMonth,
            r.baseC() == null ? HddIndex.DEFAULT_BASE_C : r.baseC(),
            strike,
            tick,
            r.capGbp() == null ? OptionalDouble.empty() : OptionalDouble.of(r.capGbp()),
            r.dailyHddDecimals() == null
                ? OptionalInt.empty()
                : OptionalInt.of(r.dailyHddDecimals())));
  }

  /**
   * Returns the city's settlement currency, or rejects a city that is not configured, without
   * reading any file (spec 006 amendment C).
   */
  private String settlementCurrency(String city) {
    String currency = settlementCurrency.get(city);
    if (currency == null) {
      throw new CityNotFoundException(
          "no settlement currency configured for city: "
              + city
              + "; configured cities: "
              + (settlementCurrency.isEmpty()
                  ? "(none)"
                  : String.join(", ", new TreeSet<>(settlementCurrency.keySet()))));
    }
    return currency;
  }

  private DailyTemps load(String city) {
    try {
      return source.load(city);
    } catch (IllegalArgumentException | CityFileNotFoundException e) {
      // Only around the load: an invalid name or a missing file is "no such city".
      throw new CityNotFoundException("no data for city: " + city, e);
    }
  }

  private static <T> T required(T value, String field) {
    if (value == null) {
      throw new InvalidRequestException("missing required field: " + field);
    }
    return value;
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
