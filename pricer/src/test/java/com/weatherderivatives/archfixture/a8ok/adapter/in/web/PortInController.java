package com.weatherderivatives.archfixture.a8ok.adapter.in.web;

import com.weatherderivatives.archfixture.a8ok.application.port.in.SomeUseCase;
import com.weatherderivatives.archfixture.a8ok.domain.exception.SomeDomainException;
import com.weatherderivatives.archfixture.a8ok.domain.model.SomeValue;

/** Test fixture: a controller using only an inbound port and domain types, passing rule A8. */
public final class PortInController {

  private final SomeUseCase useCase;

  /**
   * Creates the fixture.
   *
   * @param useCase the inbound port
   */
  public PortInController(SomeUseCase useCase) {
    this.useCase = useCase;
  }

  /**
   * Runs the use case, mapping its domain exception to a message.
   *
   * @param amount the input amount
   * @return the result amount as text, or the exception's message
   */
  public String handle(double amount) {
    try {
      return Double.toString(useCase.run(new SomeValue(amount)).amount());
    } catch (SomeDomainException e) {
      return e.getMessage();
    }
  }
}
