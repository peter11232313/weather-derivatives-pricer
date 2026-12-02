package com.weatherderivatives.archfixture.a7.application.service;

import com.weatherderivatives.archfixture.a7.adapter.out.file.SomeFileAdapter;

/** Test fixture: an application service referencing an adapter class, breaking rule A7. */
public final class AdapterDependentService {

  /** Creates the fixture. */
  public AdapterDependentService() {}

  /**
   * Returns a new adapter, so the application service depends on the adapter package.
   *
   * @return a new adapter
   */
  public SomeFileAdapter adapter() {
    return new SomeFileAdapter();
  }
}
