package com.weatherderivatives.pricer.domain.exception;

/**
 * Base of the pricer's own exceptions (ADR 0006, rule E1 of {@code docs/architecture.md}). Each
 * subclass names a business outcome; adapters map them to their protocol (the web adapter to HTTP
 * statuses). Bad arguments still use the JDK's {@link IllegalArgumentException} and {@link
 * NullPointerException}.
 */
public abstract class PricerException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates an exception.
   *
   * @param message describes the problem and names what is at fault
   */
  protected PricerException(String message) {
    super(message);
  }

  /**
   * Creates an exception wrapping a lower-level cause.
   *
   * @param message describes the problem and names what is at fault
   * @param cause the underlying exception
   */
  protected PricerException(String message, Throwable cause) {
    super(message, cause);
  }
}
