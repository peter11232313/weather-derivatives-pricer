package com.weatherderivatives.archfixture.a9.adapter.in.web;

import com.weatherderivatives.archfixture.a9.adapter.out.file.SomeOutboundAdapter;

/** Test fixture: an inbound adapter referencing an outbound adapter, breaking rule A9. */
public final class OutboundDependentController {

  /** Creates the fixture. */
  public OutboundDependentController() {}

  /**
   * Returns a new outbound adapter, so the inbound adapter depends on it.
   *
   * @return a new outbound adapter
   */
  public SomeOutboundAdapter adapter() {
    return new SomeOutboundAdapter();
  }
}
