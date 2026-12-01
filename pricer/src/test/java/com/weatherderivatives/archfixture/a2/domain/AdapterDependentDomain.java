package com.weatherderivatives.archfixture.a2.domain;

import com.weatherderivatives.archfixture.a2.adapter.out.file.SomeAdapter;

/** Test fixture: a domain class referencing an adapter class, breaking rule A2. */
public final class AdapterDependentDomain {

  /** Creates the fixture. */
  public AdapterDependentDomain() {}

  /**
   * Returns a new adapter, so the domain class depends on the adapter package.
   *
   * @return a new adapter
   */
  public SomeAdapter adapter() {
    return new SomeAdapter();
  }
}
