package com.weatherderivatives.archfixture.a5.adapter.out.file;

import com.weatherderivatives.archfixture.a5.adapter.in.web.SomeController;

/** Test fixture: an outbound adapter referencing an inbound adapter, breaking rule A5. */
public final class InboundDependentAdapter {

  /** Creates the fixture. */
  public InboundDependentAdapter() {}

  /**
   * Returns a new controller, so the outbound adapter depends on the inbound one.
   *
   * @return a new controller
   */
  public SomeController controller() {
    return new SomeController();
  }
}
