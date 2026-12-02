package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import java.time.YearMonth;

/**
 * JSON body of {@code POST /backtest} (spec 006 amendment E): the contract terms of {@code POST
 * /price} plus the training start and the target seasons. Boxed types so a missing field is
 * detected, not read as 0.
 *
 * @param city city name, e.g. {@code london}
 * @param type call, put or swap
 * @param firstMonth first accrual month
 * @param lastMonth last accrual month
 * @param strikeHddDegC strike, °C·day
 * @param tickGbpPerDegC GBP per index point
 * @param capGbp cap in GBP; null means uncapped
 * @param dailyHddDecimals daily HDD rounding; null means full precision
 * @param baseC base temperature, °C; null means 18
 * @param firstSeasonYear first training season of every target (expanding window)
 * @param firstTargetSeasonYear first target season; at least 10 seasons after {@code
 *     firstSeasonYear}
 * @param lastTargetSeasonYear last target season (inclusive)
 * @param ou OU options; null means the four season-based methods only
 */
public record BacktestRequest(
    String city,
    ContractType type,
    YearMonth firstMonth,
    YearMonth lastMonth,
    Double strikeHddDegC,
    Double tickGbpPerDegC,
    Double capGbp,
    Integer dailyHddDecimals,
    Double baseC,
    Integer firstSeasonYear,
    Integer firstTargetSeasonYear,
    Integer lastTargetSeasonYear,
    BacktestOuRequest ou)
    implements ContractTermsRequest {}
