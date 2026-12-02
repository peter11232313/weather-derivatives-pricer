package com.weatherderivatives.pricer.domain.pricing;

import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Rejects a target season inside the season window: it would feed both the trend fit and the burn,
 * so its own outcome would enter its price (spec 006 amendment A). A target after the window is a
 * walk-forward price; one before it is allowed but is a hindcast (the trend is fitted on later
 * seasons). With {@code first > last} the window is empty and the library reports the range.
 */
public final class LookAheadGuard {

  private LookAheadGuard() {}

  /**
   * Rejects look-ahead.
   *
   * @param targetSeasonYear the season to price, if any
   * @param firstSeasonYear first season of the window
   * @param lastSeasonYear last season of the window
   * @throws NullPointerException if {@code targetSeasonYear} is null
   * @throws InvalidRequestException if the target lies in {@code first..last}; the message names
   *     the three years and suggests a walk-forward year
   */
  public static void reject(OptionalInt targetSeasonYear, int firstSeasonYear, int lastSeasonYear) {
    Objects.requireNonNull(targetSeasonYear, "targetSeasonYear");
    if (targetSeasonYear.isEmpty()) {
      return;
    }
    int target = targetSeasonYear.getAsInt();
    if (firstSeasonYear <= target && target <= lastSeasonYear) {
      throw new InvalidRequestException(
          "targetSeasonYear "
              + target
              + " is inside the season window firstSeasonYear..lastSeasonYear ("
              + firstSeasonYear
              + ".."
              + lastSeasonYear
              + "): look-ahead (the priced season would feed its own price); for a walk-forward"
              + " back-test use a year after "
              + lastSeasonYear
              + " (e.g. "
              + (lastSeasonYear + 1L)
              + "); a year before "
              + firstSeasonYear
              + " is allowed but is a hindcast fitted on later seasons");
    }
  }
}
