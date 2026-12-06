package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertOk;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.body;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.getCities;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.config.PricerProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Spec 006 amendment F AC3: no configured city gives 200 {@code {"cities":[]}}. {@code
 * spring.config.name} points at a file that does not exist, so {@code application.properties}
 * (which configures {@code london}) is not loaded and the currency map is empty.
 */
@SpringBootTest(properties = "spring.config.name=no-such-config")
@AutoConfigureMockMvc
class CitiesEndpointEmptyConfigTest {

  @Autowired MockMvc mvc;

  @Autowired PricerProperties properties;

  @Test
  void amendmentF_ac3_precondition_noCityConfigured() {
    assertTrue(
        properties.settlementCurrency().isEmpty(),
        () -> "expected no configured city but was: " + properties.settlementCurrency());
  }

  @Test
  void amendmentF_ac3_noConfiguredCity_200EmptyList() throws Exception {
    MockHttpServletResponse response = getCities(mvc);
    assertOk(response);
    assertEquals("{\"cities\":[]}", body(response));
  }
}
