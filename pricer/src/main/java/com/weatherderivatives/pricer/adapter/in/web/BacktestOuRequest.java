package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.RunBacktestUseCase;

/**
 * Optional {@code ou} object of a {@link BacktestRequest}: adds the daily OU simulation to the
 * backtest (spec 006 amendment E). Boxed types so a missing field is detected, not read as 0.
 *
 * @param paths paths per target in {@value RunBacktestUseCase#MIN_BACKTEST_OU_PATHS}..{@value
 *     RunBacktestUseCase#MAX_BACKTEST_OU_PATHS}, with paths × targets at most {@value
 *     RunBacktestUseCase#MAX_BACKTEST_PATH_TARGETS}; null means {@value
 *     RunBacktestUseCase#DEFAULT_BACKTEST_OU_PATHS}
 * @param seed base seed, required; target y uses {@code seed + y}
 */
public record BacktestOuRequest(Integer paths, Long seed) {}
