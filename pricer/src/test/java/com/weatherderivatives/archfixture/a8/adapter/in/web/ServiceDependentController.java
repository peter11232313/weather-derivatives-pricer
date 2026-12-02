package com.weatherderivatives.archfixture.a8.adapter.in.web;

import com.weatherderivatives.archfixture.a8.application.service.SomeService;

/** Test fixture: a controller referencing an application service, breaking rule A8. */
public final class ServiceDependentController {

  /** Creates the fixture. */
  public ServiceDependentController() {}

  /**
   * Returns a new service, so the controller depends on the application service package.
   *
   * @return a new service
   */
  public SomeService service() {
    return new SomeService();
  }
}
