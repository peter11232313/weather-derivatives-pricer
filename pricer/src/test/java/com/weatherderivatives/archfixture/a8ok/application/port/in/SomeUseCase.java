package com.weatherderivatives.archfixture.a8ok.application.port.in;

import com.weatherderivatives.archfixture.a8ok.domain.model.SomeValue;

/** Test fixture: an inbound port that the A8 passing controller fixture uses. */
public interface SomeUseCase {

  /**
   * Runs the use case.
   *
   * @param input the input
   * @return the result
   */
  SomeValue run(SomeValue input);
}
