package com.weatherderivatives.pricer.adapter.in.web;

/**
 * The OU settings a backtest ran with (spec 006 amendment E).
 *
 * @param paths paths per target actually run (the default when the request gave none)
 * @param seed base seed; target y used {@code seed + y}
 */
public record BacktestOuDto(int paths, long seed) {}
