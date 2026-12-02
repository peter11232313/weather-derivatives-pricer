package com.weatherderivatives.pricer.adapter.in.web;

/**
 * One method's scores over the target seasons (spec 008; served by spec 006 amendment E). Errors
 * are predicted minus realised.
 *
 * @param method BURN, NORMAL, DETRENDED_BURN, DETRENDED_NORMAL or OU
 * @param targetCount number of target seasons
 * @param payoffBiasGbp mean payoff error, GBP
 * @param payoffBiasStdErrorGbp its standard error, or null with one target
 * @param payoffRmseGbp root mean square payoff error, GBP
 * @param indexBiasHddDegC mean index error, °C·day
 * @param indexBiasStdErrorHddDegC its standard error, or null with one target
 * @param insideCount targets whose realised index lies in the 5–95% range
 * @param coverage90 {@code insideCount / targetCount}
 * @param meanCrpsHddDegC mean CRPS of the index forecast, °C·day
 * @param pairedCrpsDiffHddDegC mean per-target CRPS minus DETRENDED_NORMAL's, °C·day
 * @param pairedCrpsDiffStdErrorHddDegC its standard error, or null with one target
 */
public record MethodSummaryDto(
    String method,
    int targetCount,
    double payoffBiasGbp,
    Double payoffBiasStdErrorGbp,
    double payoffRmseGbp,
    double indexBiasHddDegC,
    Double indexBiasStdErrorHddDegC,
    int insideCount,
    double coverage90,
    double meanCrpsHddDegC,
    double pairedCrpsDiffHddDegC,
    Double pairedCrpsDiffStdErrorHddDegC) {}
