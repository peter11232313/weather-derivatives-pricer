package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.PriceContractUseCase;

/**
 * Optional {@code ou} object of a {@link PriceRequest}: asks for the daily seasonal
 * Ornstein–Uhlenbeck simulation price (spec 006 amendment D). Boxed types so a missing field is
 * detected, not read as 0.
 *
 * @param paths number of Monte Carlo paths in {@value #MIN_API_PATHS}..{@value #MAX_API_PATHS} (at
 *     least 2, so the standard error is defined); null means {@value #DEFAULT_PATHS}
 * @param seed random seed (required: results must be reproducible)
 */
public record OuRequest(Integer paths, Long seed) {

  /** Paths run when {@code paths} is absent (spec 007 decision 2). */
  public static final int DEFAULT_PATHS = PriceContractUseCase.DEFAULT_OU_PATHS;

  /** Smallest {@code paths} the API accepts: one path has no standard error (review round 1). */
  public static final int MIN_API_PATHS = PriceContractUseCase.MIN_OU_PATHS;

  /** Largest {@code paths} the API accepts, which bounds the request time (amendment D). */
  public static final int MAX_API_PATHS = PriceContractUseCase.MAX_OU_PATHS;
}
