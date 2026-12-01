package com.weatherderivatives.archfixture.a3.domain;

import java.time.LocalDate;

/** Test fixture: a domain class calling the no-argument {@code LocalDate.now()}, breaking A3. */
public final class HiddenClockDomain {

  /** Creates the fixture. */
  public HiddenClockDomain() {}

  /**
   * Reads the system clock.
   *
   * @return today's date from the hidden system clock
   */
  public LocalDate today() {
    return LocalDate.now();
  }
}
