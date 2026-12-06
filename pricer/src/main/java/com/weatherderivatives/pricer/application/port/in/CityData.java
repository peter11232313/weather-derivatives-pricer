package com.weatherderivatives.pricer.application.port.in;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * One configured city and its data (spec 006 amendment F): either a data range or the reason there
 * is none, never both. No nulls: an absent part is an empty {@code Optional}.
 *
 * @param city city name
 * @param currency settlement currency
 * @param data the data range, when the city's data loaded
 * @param unavailableReason why there is no data, when it did not
 */
public record CityData(
    String city,
    String currency,
    Optional<DataRange> data,
    Optional<UnavailableReason> unavailableReason) {

  /**
   * Checks the entry.
   *
   * @throws NullPointerException if a component is null (names it)
   * @throws IllegalArgumentException unless exactly one of {@code data} and {@code
   *     unavailableReason} is present (names both)
   */
  public CityData {
    Objects.requireNonNull(city, "city");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(data, "data");
    Objects.requireNonNull(unavailableReason, "unavailableReason");
    if (data.isPresent() == unavailableReason.isPresent()) {
      throw new IllegalArgumentException(
          "exactly one of data and unavailableReason must be present for city "
              + city
              + " but data is "
              + (data.isPresent() ? "present" : "empty")
              + " and unavailableReason is "
              + (unavailableReason.isPresent() ? "present" : "empty"));
    }
  }

  /**
   * A city with data.
   *
   * @param city city name
   * @param currency settlement currency
   * @param data the data range
   * @return the entry
   * @throws NullPointerException if an argument is null (names it)
   */
  public static CityData available(String city, String currency, DataRange data) {
    return new CityData(
        city, currency, Optional.of(Objects.requireNonNull(data, "data")), Optional.empty());
  }

  /**
   * A city without usable data.
   *
   * @param city city name
   * @param currency settlement currency
   * @param reason why
   * @return the entry
   * @throws NullPointerException if an argument is null (names it)
   */
  public static CityData unavailable(String city, String currency, UnavailableReason reason) {
    return new CityData(
        city,
        currency,
        Optional.empty(),
        Optional.of(Objects.requireNonNull(reason, "unavailableReason")));
  }

  /**
   * The span of a city's data.
   *
   * @param firstDay first day with data
   * @param lastDay last day with data
   * @param dayCount days with data; fewer than the span means gaps
   */
  public record DataRange(LocalDate firstDay, LocalDate lastDay, int dayCount) {

    /**
     * Checks the range.
     *
     * @throws NullPointerException if a day is null (names it)
     * @throws IllegalArgumentException if {@code firstDay} is after {@code lastDay}, or {@code
     *     dayCount} is below 1 or above the span in days (names the values)
     */
    public DataRange {
      Objects.requireNonNull(firstDay, "firstDay");
      Objects.requireNonNull(lastDay, "lastDay");
      if (firstDay.isAfter(lastDay)) {
        throw new IllegalArgumentException("firstDay " + firstDay + " is after lastDay " + lastDay);
      }
      long span = ChronoUnit.DAYS.between(firstDay, lastDay) + 1;
      if (dayCount < 1 || dayCount > span) {
        throw new IllegalArgumentException(
            "dayCount must be in 1.."
                + span
                + " for "
                + firstDay
                + ".."
                + lastDay
                + " but was "
                + dayCount);
      }
    }
  }

  /** Why a configured city has no usable data. */
  public enum UnavailableReason {
    /** Invalid name or no data file. */
    NO_DATA,
    /** The file fails the loader's checks, or has no rows. */
    DATA_ERROR
  }
}
