package com.weatherderivatives.pricer.adapter.in.web;

import java.util.List;

/**
 * JSON body of a successful {@code POST /price}.
 *
 * @param city city name
 * @param currency settlement currency of every amount in the response (spec 006 amendment C)
 * @param seasons seasons in year order
 * @param burn burn summary
 * @param normal normal-model expected payoff
 * @param detrended detrended results, or null without a target season
 * @param ou daily OU simulation price, or null when not requested (spec 006 amendment D)
 */
public record PriceResponse(
    String city,
    String currency,
    List<SeasonDto> seasons,
    BurnDto burn,
    NormalDto normal,
    DetrendedDto detrended,
    OuDto ou) {}
