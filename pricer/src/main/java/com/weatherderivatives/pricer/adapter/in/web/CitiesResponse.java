package com.weatherderivatives.pricer.adapter.in.web;

import java.util.List;

/**
 * JSON body returned by {@code GET /cities} (spec 006 amendment F).
 *
 * @param cities one per configured city, sorted by name; empty when none is configured
 */
public record CitiesResponse(List<CityDto> cities) {}
