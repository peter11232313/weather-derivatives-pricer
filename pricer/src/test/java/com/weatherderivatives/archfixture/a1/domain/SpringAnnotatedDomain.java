package com.weatherderivatives.archfixture.a1.domain;

import org.springframework.stereotype.Component;

/** Test fixture: a domain class annotated with Spring's {@code @Component}, breaking rule A1. */
@Component
public final class SpringAnnotatedDomain {

  /** Creates the fixture. */
  public SpringAnnotatedDomain() {}
}
