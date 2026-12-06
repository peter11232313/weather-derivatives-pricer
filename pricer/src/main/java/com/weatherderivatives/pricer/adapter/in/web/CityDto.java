package com.weatherderivatives.pricer.adapter.in.web;

/**
 * One configured city in {@code GET /cities} (spec 006 amendment F).
 *
 * @param city city name
 * @param currency settlement currency
 * @param dataAvailable whether the city's data loaded
 * @param firstDay first day with data (ISO date), or null when not available
 * @param lastDay last day with data (ISO date), or null when not available
 * @param dayCount days with data (fewer than the span means gaps), or null when not available
 * @param unavailableReason {@code no_data} or {@code data_error}, or null when available
 */
public record CityDto(
    String city,
    String currency,
    boolean dataAvailable,
    String firstDay,
    String lastDay,
    Integer dayCount,
    String unavailableReason) {}
