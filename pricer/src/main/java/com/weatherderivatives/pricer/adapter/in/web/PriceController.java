package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.PriceContractUseCase;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /price} and {@code GET /health} (spec 006): maps the request to a command, calls the
 * {@link PriceContractUseCase} (the inbound port) and maps the result to the response (spec 009b).
 */
@RestController
public class PriceController {

  private final PriceContractUseCase useCase;

  /**
   * Creates the controller.
   *
   * @param useCase the pricing use case
   */
  public PriceController(PriceContractUseCase useCase) {
    this.useCase = useCase;
  }

  /**
   * Prices a contract.
   *
   * @param request the JSON request
   * @return the prices
   */
  @PostMapping(path = "/price", consumes = "application/json", produces = "application/json")
  public PriceResponse price(@RequestBody PriceRequest request) {
    return PriceWebMapper.toResponse(useCase.price(PriceWebMapper.toCommand(request)));
  }

  /**
   * Liveness check.
   *
   * @return {@code {"status":"ok"}}
   */
  @GetMapping(path = "/health", produces = "application/json")
  public Map<String, String> health() {
    return Map.of("status", "ok");
  }
}
