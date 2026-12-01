package com.weatherderivatives.pricer.domain.backtest;

/** The pricing methods a backtest compares (spec 008), in report order. */
public enum Method {
  /** Burn analysis on the raw training seasons (spec 003). */
  BURN,
  /** A normal fitted to the raw training indices (spec 005). */
  NORMAL,
  /** Burn analysis on the training seasons shifted to the target's trend level (spec 004). */
  DETRENDED_BURN,
  /** A normal fitted to the shifted training indices (spec 005); the paired-CRPS reference. */
  DETRENDED_NORMAL,
  /** Monte Carlo under the daily OU model (spec 007). */
  OU
}
