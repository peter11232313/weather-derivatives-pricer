package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.ListCitiesUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /cities} (spec 006 amendment F): calls the {@link ListCitiesUseCase} (the inbound
 * port) and maps its result to the response. Query parameters are ignored.
 */
@RestController
public class CitiesController {

  private final ListCitiesUseCase useCase;

  /**
   * Creates the controller.
   *
   * @param useCase the list-cities use case
   */
  public CitiesController(ListCitiesUseCase useCase) {
    this.useCase = useCase;
  }

  /**
   * Lists the configured cities and their data.
   *
   * @return one entry per configured city, sorted by name
   */
  @GetMapping(path = "/cities", produces = "application/json")
  public CitiesResponse cities() {
    return CitiesWebMapper.toResponse(useCase.listCities());
  }
}
