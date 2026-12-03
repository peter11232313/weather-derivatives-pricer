package com.weatherderivatives.pricer.adapter.in.web;

/**
 * The yearly random effect an OU price used (spec 007 amendment A).
 *
 * @param sigmaUC standard deviation of the per-season shift, °C; 0 means spec 007's model
 * @param seasonCount historical seasons the estimate used (at least 10 for a non-zero value)
 * @param observedVarianceC2 variance of the season-mean deseasonalised temperature, °C², or null
 *     with fewer than 2 seasons
 * @param arImpliedVarianceC2 the part the daily AR(1) explains, °C², or null with no season
 */
public record OuYearlyEffectDto(
    double sigmaUC, int seasonCount, Double observedVarianceC2, Double arImpliedVarianceC2) {}
