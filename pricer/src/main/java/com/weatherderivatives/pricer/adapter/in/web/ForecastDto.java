package com.weatherderivatives.pricer.adapter.in.web;

/**
 * One method's forecast for one target season, fitted on the seasons before it, and its score (spec
 * 008; served by spec 006 amendment E).
 *
 * @param method BURN, NORMAL, DETRENDED_BURN, DETRENDED_NORMAL or OU
 * @param expectedPayoffGbp predicted expected payoff, GBP
 * @param meanIndexHddDegC predicted mean index, °C·day
 * @param sdIndexHddDegC predicted index standard deviation, °C·day
 * @param indexQ05HddDegC predicted 5% index quantile, °C·day
 * @param indexQ95HddDegC predicted 95% index quantile, °C·day
 * @param crpsHddDegC CRPS of the index forecast against the realised index, °C·day
 * @param inside90 whether the realised index lies in the 5–95% range
 */
public record ForecastDto(
    String method,
    double expectedPayoffGbp,
    double meanIndexHddDegC,
    double sdIndexHddDegC,
    double indexQ05HddDegC,
    double indexQ95HddDegC,
    double crpsHddDegC,
    boolean inside90) {}
