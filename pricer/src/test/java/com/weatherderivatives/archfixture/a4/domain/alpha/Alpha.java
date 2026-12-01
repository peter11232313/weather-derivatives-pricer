package com.weatherderivatives.archfixture.a4.domain.alpha;

import com.weatherderivatives.archfixture.a4.domain.beta.Beta;

/** Test fixture: references {@link Beta}, which references back, breaking rule A4 (cycle). */
public final class Alpha {

  /** Creates the fixture. */
  public Alpha() {}

  /**
   * Returns a new {@link Beta}, so this package depends on the beta package.
   *
   * @return a new beta
   */
  public Beta beta() {
    return new Beta();
  }
}
