package com.weatherderivatives.pricer.adapter.in.web;

import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.assertError;
import static com.weatherderivatives.pricer.adapter.in.web.ApiTestSupport.body;
import static com.weatherderivatives.pricer.adapter.in.web.CitiesEndpointTest.getCities;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Spec 006 amendment F (Scope: "any other exception is a 500, as everywhere else"): a source that
 * throws an unexpected exception fails the whole list with 500 {@code internal_error} and no
 * internals. The configured city is {@code london} from {@code application.properties}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CitiesEndpointInternalErrorTest {

  /** Message of the unexpected failure: it must not leak into the response. */
  static final String SECRET = "boom at C:\\secret\\path";

  @TestConfiguration
  static class FailingSourceConfig {
    @Bean
    @Primary
    TemperatureSource failingTemperatureSource() {
      return city -> {
        throw new RuntimeException(SECRET);
      };
    }
  }

  @Autowired MockMvc mvc;

  @Test
  void amendmentF_unexpectedException_500InternalError_noInternals() throws Exception {
    MockHttpServletResponse response = getCities(mvc);

    String message = assertError(response, 500, "internal_error");
    String text = body(response);
    for (String leak :
        new String[] {
          "boom",
          "secret",
          "C:\\",
          "C:\\\\",
          "\\path",
          "Exception",
          "RuntimeException",
          "java.",
          "com.weatherderivatives",
          "\tat ",
          ".java:",
          "london",
        }) {
      assertFalse(text.contains(leak), () -> "response leaks '" + leak + "': " + text);
    }
    assertFalse(message.toLowerCase(Locale.ROOT).contains("trace"), () -> "message: " + message);
  }
}
