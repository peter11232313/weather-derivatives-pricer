package com.weatherderivatives.archfixture.a8.adapter.in.web;

import com.weatherderivatives.archfixture.a8.application.port.out.SomeOutboundPort;

/** Test fixture: a controller referencing an outbound port, breaking rule A8. */
public final class PortOutDependentController {

  /** Creates the fixture. */
  public PortOutDependentController() {}

  /**
   * Loads through an outbound port, so the controller depends on the port.out package.
   *
   * @param port the outbound port
   * @return the loaded value
   */
  public String load(SomeOutboundPort port) {
    return port.load();
  }
}
