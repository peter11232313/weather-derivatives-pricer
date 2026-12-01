package com.weatherderivatives.pricer.adapter.in.web;

/**
 * Daily seasonal OU simulation price for the target season (spec 006 amendment D). Amounts are
 * undiscounted, with no risk loading.
 *
 * @param targetSeasonYear the season priced
 * @param paths Monte Carlo paths run
 * @param seed random seed used
 * @param accrualDays days in the accrual period
 * @param expectedPayoffGbp mean payoff over the paths, GBP
 * @param stdErrorGbp Monte Carlo standard error of that mean (payoff sd / √paths), GBP
 * @param payoffStdDevGbp standard deviation of the path payoffs, GBP
 * @param minPayoffGbp smallest path payoff, GBP
 * @param maxPayoffGbp largest path payoff, GBP
 * @param meanIndexHddDegC mean simulated index, °C·day
 * @param sdIndexHddDegC standard deviation of the simulated index, °C·day
 * @param indexQ05HddDegC 5% quantile of the simulated index, °C·day
 * @param indexQ50HddDegC median of the simulated index, °C·day
 * @param indexQ95HddDegC 95% quantile of the simulated index, °C·day
 * @param model the fitted model
 * @param varianceRatio simulated index variance over the detrended historical one ({@code
 *     detrended.normal.sdIndexHddDegC}²), or null when the historical sd is 0
 * @param varianceRatioWithinBand whether 0.8 ≤ {@code varianceRatio} ≤ 1.2 (false when it is null);
 *     a rough flag, since the historical variance from 10–30 seasons is itself uncertain
 */
public record OuDto(
    int targetSeasonYear,
    int paths,
    long seed,
    int accrualDays,
    double expectedPayoffGbp,
    double stdErrorGbp,
    double payoffStdDevGbp,
    double minPayoffGbp,
    double maxPayoffGbp,
    double meanIndexHddDegC,
    double sdIndexHddDegC,
    double indexQ05HddDegC,
    double indexQ50HddDegC,
    double indexQ95HddDegC,
    OuModelDto model,
    Double varianceRatio,
    boolean varianceRatioWithinBand) {}
