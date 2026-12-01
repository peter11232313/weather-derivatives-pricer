package com.weatherderivatives.pricer.adapter.in.web;

/** A client error in the request (a missing field or a term the library rejects); mapped to 400. */
public final class InvalidRequestException extends RuntimeException {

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
