package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.time.LocalDate;
import java.util.Objects;

/**
 * The calendar days the OU model is fitted on (spec 006 amendment D; one home for the API and the
 * backtest since spec 009b).
 *
 * <p>The window is the calendar years of the season window, {@code first-01-01..last-12-31}. A
 * hindcast target season (before {@code first}) that crosses the year end can end inside that
 * window, which would feed its own days into the fit; the window then starts the day after its
 * accrual ends (spec 006 amendment D, review round 1). After a trim the fit holds Apr–Dec of {@code
 * first} once more than Jan–Mar; the harmonics are fitted jointly with the trend, so the effect on
 * the trend is second-order.
 *
 * @param firstDay first fitted day (inclusive)
 * @param lastDay last fitted day (inclusive)
 */
public record OuFitWindow(LocalDate firstDay, LocalDate lastDay) {

  /**
   * Checks the window.
   *
   * @throws NullPointerException if a day is null (names it)
   * @throws IllegalArgumentException if {@code firstDay} is after {@code lastDay} (names both)
   */
  public OuFitWindow {
    Objects.requireNonNull(firstDay, "firstDay");
    Objects.requireNonNull(lastDay, "lastDay");
    if (firstDay.isAfter(lastDay)) {
      throw new IllegalArgumentException(
          "OU fit window firstDay " + firstDay + " is after lastDay " + lastDay);
    }
  }

  /**
   * Returns the fit window for a season window and a target season. The backtest passes {@code
   * lastSeasonYear = target - 1}, so its window is {@code first-01-01..(target-1)-12-31}.
   *
   * @param contract the contract; its accrual months decide the hindcast trim
   * @param firstSeasonYear first season of the window
   * @param lastSeasonYear last season of the window
   * @param targetSeasonYear the season to price
   * @return the fit window
   * @throws NullPointerException if {@code contract} is null
   * @throws IllegalArgumentException if {@code firstSeasonYear > lastSeasonYear} (names both)
   * @throws java.time.DateTimeException if a year is outside {@link LocalDate}'s range
   */
  public static OuFitWindow of(
      HddContract contract, int firstSeasonYear, int lastSeasonYear, int targetSeasonYear) {
    Objects.requireNonNull(contract, "contract");
    if (firstSeasonYear > lastSeasonYear) {
      throw new IllegalArgumentException(
          "firstSeasonYear "
              + firstSeasonYear
              + " is after lastSeasonYear "
              + lastSeasonYear
              + ": the OU fit window is empty");
    }
    LocalDate calendarFirstDay = LocalDate.of(firstSeasonYear, 1, 1);
    LocalDate lastDay = LocalDate.of(lastSeasonYear, 12, 31);
    LocalDate firstDay = calendarFirstDay;
    if (targetSeasonYear < firstSeasonYear) {
      LocalDate targetAccrualEnd = contract.forSeason(targetSeasonYear).accrualEndInclusive();
      if (!targetAccrualEnd.isBefore(calendarFirstDay)) {
        firstDay = targetAccrualEnd.plusDays(1);
      }
    }
    return new OuFitWindow(firstDay, lastDay);
  }
}
