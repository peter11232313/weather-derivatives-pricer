package com.weatherderivatives.pricer.adapter.in.web;

import java.util.List;

/**
 * One target season: what happened and what each method forecast (spec 006 amendment E).
 *
 * @param seasonYear the target season
 * @param realisedIndexHddDegC realised index, °C·day
 * @param realisedPayoffGbp realised payoff, GBP
 * @param forecasts one per method, in the summaries' order
 */
public record TargetOutcomeDto(
    int seasonYear,
    double realisedIndexHddDegC,
    double realisedPayoffGbp,
    List<ForecastDto> forecasts) {}
