package com.weatherderivatives.archfixture.a4.domain.beta;

import com.weatherderivatives.archfixture.a4.domain.alpha.Alpha;

/** Test fixture: references {@link Alpha}, which references back, breaking rule A4 (cycle). */
public final class Beta {

  /** Creates the fixture. */
  public Beta() {}

  /**
   * Returns a new {@link Alpha}, so this package depends on the alpha package.
   *
   * @return a new alpha
   */
  public Alpha alpha() {
    return new Alpha();
  }
}
