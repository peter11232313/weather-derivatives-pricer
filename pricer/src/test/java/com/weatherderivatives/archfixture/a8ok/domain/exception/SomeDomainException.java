package com.weatherderivatives.archfixture.a8ok.domain.exception;

/** Test fixture: a domain exception that the A8 passing controller fixture catches. */
public final class SomeDomainException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the fixture.
   *
   * @param message the message
   */
  public SomeDomainException(String message) {
    super(message);
  }
}
