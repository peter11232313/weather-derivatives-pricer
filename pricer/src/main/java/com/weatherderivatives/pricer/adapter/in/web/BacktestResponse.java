package com.weatherderivatives.pricer.adapter.in.web;

import java.util.List;

/**
 * JSON body returned by {@code POST /backtest} (spec 006 amendment E).
 *
 * @param city the backtested city
 * @param currency the city's settlement currency
 * @param firstSeasonYear first training season of every target
 * @param firstTargetSeasonYear first target season
 * @param lastTargetSeasonYear last target season
 * @param ou the OU settings run, or null when OU was not requested
 * @param summaries one per method, in the order BURN, NORMAL, DETRENDED_BURN, DETRENDED_NORMAL, OU
 * @param targets one per target season, in order
 */
public record BacktestResponse(
    String city,
    String currency,
    int firstSeasonYear,
    int firstTargetSeasonYear,
    int lastTargetSeasonYear,
    BacktestOuDto ou,
    List<MethodSummaryDto> summaries,
    List<TargetOutcomeDto> targets) {}
