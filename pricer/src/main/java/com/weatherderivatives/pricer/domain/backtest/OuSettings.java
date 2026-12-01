package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.domain.pricing.OuSimulation;

/**
 * Monte Carlo settings for the OU method of a backtest. Target season {@code y} uses the seed
 * {@code seed + y} (plain {@code long} addition, which wraps), so a target's result does not depend
 * on which other targets are run.
 *
 * @param paths number of paths per target, {@value #MIN_PATHS}..{@value #MAX_PATHS}
 * @param seed base seed
 */
public record OuSettings(int paths, long seed) {

  /** Default number of paths per target. */
  public static final int DEFAULT_PATHS = 20_000;

  /** Fewest paths: one path has no standard deviation. */
  public static final int MIN_PATHS = 2;

  /** Most paths, as {@link OuSimulation#MAX_PATHS}. */
  public static final int MAX_PATHS = OuSimulation.MAX_PATHS;

  /**
   * Validates the settings.
   *
   * @throws IllegalArgumentException if {@code paths} is outside {@value #MIN_PATHS}..{@value
   *     #MAX_PATHS} (names it and the value)
   */
  public OuSettings {
    if (paths < MIN_PATHS || paths > MAX_PATHS) {
      throw new IllegalArgumentException(
          "paths must be in " + MIN_PATHS + ".." + MAX_PATHS + " but was " + paths);
    }
  }

  /**
   * Settings with {@value #DEFAULT_PATHS} paths.
   *
   * @param seed base seed
   * @return the settings
   */
  public static OuSettings withDefaultPaths(long seed) {
    return new OuSettings(DEFAULT_PATHS, seed);
  }
}
