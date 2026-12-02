package com.weatherderivatives.archfixture.a8.application.port.out;

/** Test fixture: an outbound port that the A8 controller fixture depends on. */
public interface SomeOutboundPort {

  /**
   * Loads something.
   *
   * @return a value
   */
  String load();
}
