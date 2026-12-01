package com.weatherderivatives.archfixture.a3ok.domain;

import java.time.Clock;
import java.time.LocalDate;

/** Test fixture: a domain class calling {@code LocalDate.now(Clock)}, which A3 allows. */
public final class InjectedClockDomain {

  /** Creates the fixture. */
  public InjectedClockDomain() {}

  /**
   * Reads the given clock.
   *
   * @param clock the injected clock
   * @return today's date from {@code clock}
   */
  public LocalDate today(Clock clock) {
    return LocalDate.now(clock);
  }
}
