package com.weatherderivatives.pricer.adapter.in.web;

import java.time.LocalDate;
import java.util.List;

/**
 * The fitted daily OU model behind an {@link OuDto} (spec 006 amendment D, spec 007).
 *
 * @param fitFirstDay first day of the fit window
 * @param fitLastDay last day of the fit window
 * @param dayCount days with data in the window
 * @param pairCount consecutive-day pairs used for the AR(1) coefficient
 * @param ar1Phi daily AR(1) coefficient φ
 * @param meanReversionPerDay mean-reversion speed −ln φ per day, or null when φ ≤ 0
 * @param trendDegCPerYear fitted linear trend of the seasonal mean, °C per year
 * @param monthlySigmaC residual standard deviation per calendar month, January first, °C
 * @param residualLag1Autocorrelation lag-1 autocorrelation of the AR(1) residuals, or null when it
 *     is undefined
 * @param yearlyEffect the yearly random effect used (spec 007 amendment A)
 */
public record OuModelDto(
    LocalDate fitFirstDay,
    LocalDate fitLastDay,
    int dayCount,
    int pairCount,
    double ar1Phi,
    Double meanReversionPerDay,
    double trendDegCPerYear,
    List<Double> monthlySigmaC,
    Double residualLag1Autocorrelation,
    OuYearlyEffectDto yearlyEffect) {}
