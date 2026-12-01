package com.weatherderivatives.pricer.domain.exception;

/** An invalid pricing request (a missing field, a term the library rejects, or a broken rule). */
public final class InvalidRequestException extends PricerException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message names the field
   */
  public InvalidRequestException(String message) {
    super(message);
  }

  /**
   * Creates the exception from a library argument error, keeping it as the cause.
   *
   * @param message names the field (the library's message)
   * @param cause the library's exception
   */
  public InvalidRequestException(String message, Throwable cause) {
    super(message, cause);
  }
}
