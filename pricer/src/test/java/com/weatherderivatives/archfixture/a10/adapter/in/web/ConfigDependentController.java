package com.weatherderivatives.archfixture.a10.adapter.in.web;

import com.weatherderivatives.archfixture.a10.config.SomeConfig;

/** Test fixture: an adapter referencing a configuration class, breaking rule A10. */
public final class ConfigDependentController {

  /** Creates the fixture. */
  public ConfigDependentController() {}

  /**
   * Returns a new configuration, so the adapter depends on the config package.
   *
   * @return a new configuration
   */
  public SomeConfig config() {
    return new SomeConfig();
  }
}
