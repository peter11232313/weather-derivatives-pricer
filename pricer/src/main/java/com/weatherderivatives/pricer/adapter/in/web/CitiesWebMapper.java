package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.CityData;
import com.weatherderivatives.pricer.application.port.in.CityData.DataRange;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps the use case's city list to {@code GET /cities}'s response (spec 006 amendment F): dates as
 * ISO strings, the reason as {@code no_data} / {@code data_error}, null where absent.
 */
final class CitiesWebMapper {

  private CitiesWebMapper() {}

  /**
   * Builds the response.
   *
   * @param cities the use case's result, already sorted
   * @return the JSON response
   */
  static CitiesResponse toResponse(List<CityData> cities) {
    List<CityDto> out = new ArrayList<>(cities.size());
    for (CityData c : cities) {
      DataRange range = c.data().orElse(null);
      out.add(
          new CityDto(
              c.city(),
              c.currency(),
              range != null,
              range == null ? null : range.firstDay().toString(),
              range == null ? null : range.lastDay().toString(),
              range == null ? null : range.dayCount(),
              c.unavailableReason().map(CitiesWebMapper::reason).orElse(null)));
    }
    return new CitiesResponse(List.copyOf(out));
  }

  private static String reason(CityData.UnavailableReason reason) {
    return switch (reason) {
      case NO_DATA -> "no_data";
      case DATA_ERROR -> "data_error";
    };
  }
}
