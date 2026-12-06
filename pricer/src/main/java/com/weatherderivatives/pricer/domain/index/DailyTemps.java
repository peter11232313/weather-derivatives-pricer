package com.weatherderivatives.pricer.domain.index;

import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * An immutable series of daily temperatures for one city, keyed by settlement day under the
 * station's observation windows (ADR 0005).
 */
public final class DailyTemps {

  private final Map<LocalDate, DailyTemp> byDate;
  private final LocalDate firstDay;
  private final LocalDate lastDay;

  private DailyTemps(Map<LocalDate, DailyTemp> byDate, LocalDate firstDay, LocalDate lastDay) {
    this.byDate = Map.copyOf(byDate);
    this.firstDay = firstDay;
    this.lastDay = lastDay;
  }

  /**
   * Builds a series from individual days.
   *
   * @param days the days, in any order
   * @return an immutable series
   * @throws TemperatureDataException if two entries share a date (the message names the date)
   * @throws NullPointerException if {@code days} or any element is null
   */
  public static DailyTemps of(Collection<DailyTemp> days) {
    Objects.requireNonNull(days, "days");
    Map<LocalDate, DailyTemp> byDate = new HashMap<>(days.size() * 2);
    LocalDate first = null;
    LocalDate last = null;
    for (DailyTemp day : days) {
      Objects.requireNonNull(day, "day");
      if (byDate.putIfAbsent(day.date(), day) != null) {
        throw new TemperatureDataException("duplicate date " + day.date());
      }
      if (first == null || day.date().isBefore(first)) {
        first = day.date();
      }
      if (last == null || day.date().isAfter(last)) {
        last = day.date();
      }
    }
    return new DailyTemps(byDate, first, last);
  }

  /**
   * Returns the entry for a day.
   *
   * @param date settlement day D under the station's Tmax/Tmin observation windows (ADR 0005)
   * @return the day's temperatures
   * @throws TemperatureDataException if the series has no entry for {@code date} (the message names
   *     the date)
   */
  public DailyTemp get(LocalDate date) {
    DailyTemp day = byDate.get(date);
    if (day == null) {
      throw new TemperatureDataException("missing temperature for " + date);
    }
    return day;
  }

  /**
   * Returns the entry for a day if the series has one (spec 007: the OU fit skips missing days).
   *
   * @param date settlement day D under the station's Tmax/Tmin observation windows (ADR 0005)
   * @return the day's temperatures, or empty if the series has no entry for {@code date}
   * @throws NullPointerException if {@code date} is null
   */
  public Optional<DailyTemp> find(LocalDate date) {
    Objects.requireNonNull(date, "date");
    return Optional.ofNullable(byDate.get(date));
  }

  /**
   * Returns the number of days in the series.
   *
   * @return number of days
   */
  public int size() {
    return byDate.size();
  }

  /**
   * First day with data (spec 006 amendment F). O(1): tracked when the series is built.
   *
   * @return the earliest date
   * @throws NoSuchElementException if the series is empty (the loader loads a zero-row file as an
   *     empty series)
   */
  public LocalDate firstDay() {
    if (firstDay == null) {
      throw new NoSuchElementException("empty series has no first day");
    }
    return firstDay;
  }

  /**
   * Last day with data (spec 006 amendment F). O(1): tracked when the series is built.
   *
   * @return the latest date
   * @throws NoSuchElementException if the series is empty
   */
  public LocalDate lastDay() {
    if (lastDay == null) {
      throw new NoSuchElementException("empty series has no last day");
    }
    return lastDay;
  }
}
