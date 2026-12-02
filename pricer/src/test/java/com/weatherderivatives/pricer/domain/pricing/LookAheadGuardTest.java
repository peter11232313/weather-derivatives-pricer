package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec 009b AC5 (look-ahead is the first check) and the move of the rule out of {@code
 * PriceService.rejectLookAhead}: the message is copied verbatim from there and must not change.
 */
class LookAheadGuardTest {

  /** Today's text from {@code PriceService.rejectLookAhead}. */
  private static String lookAheadMessage(int target, int first, int last) {
    return "targetSeasonYear "
        + target
        + " is inside the season window firstSeasonYear..lastSeasonYear ("
        + first
        + ".."
        + last
        + "): look-ahead (the priced season would feed its own price); for a walk-forward"
        + " back-test use a year after "
        + last
        + " (e.g. "
        + (last + 1L)
        + "); a year before "
        + first
        + " is allowed but is a hindcast fitted on later seasons";
  }

  @Test
  void ac5_target2005InWindow2001to2010_exactLookAheadMessage() {
    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class,
            () -> LookAheadGuard.reject(OptionalInt.of(2005), 2001, 2010));

    assertEquals(
        "targetSeasonYear 2005 is inside the season window firstSeasonYear..lastSeasonYear"
            + " (2001..2010): look-ahead (the priced season would feed its own price); for a"
            + " walk-forward back-test use a year after 2010 (e.g. 2011); a year before 2001 is"
            + " allowed but is a hindcast fitted on later seasons",
        e.getMessage());
  }

  @ParameterizedTest(name = "[{index}] target {0}")
  @ValueSource(ints = {2001, 2005, 2010})
  void ac5_targetInsideWindow_invalidRequestWithTodaysMessage(int target) {
    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class,
            () -> LookAheadGuard.reject(OptionalInt.of(target), 2001, 2010));

    assertEquals(lookAheadMessage(target, 2001, 2010), e.getMessage());
  }

  static Stream<Arguments> allowed() {
    return Stream.of(
        Arguments.of("no target", OptionalInt.empty(), 2001, 2010),
        Arguments.of("target before window (hindcast)", OptionalInt.of(2000), 2001, 2010),
        Arguments.of("target after window (walk-forward)", OptionalInt.of(2011), 2001, 2010),
        Arguments.of("first > last, target between", OptionalInt.of(2005), 2010, 2001),
        Arguments.of("first > last, no target", OptionalInt.empty(), 2010, 2001));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("allowed")
  void ac5_targetNotInsideWindow_noException(
      String label, OptionalInt target, int first, int last) {
    assertDoesNotThrow(() -> LookAheadGuard.reject(target, first, last), label);
  }

  @Test
  void ac5_lastIsIntMax_suggestedYearDoesNotOverflow() {
    InvalidRequestException e =
        assertThrows(
            InvalidRequestException.class,
            () -> LookAheadGuard.reject(OptionalInt.of(2005), 2001, Integer.MAX_VALUE));

    assertTrue(e.getMessage().contains("(e.g. 2147483648)"), e.getMessage());
    assertEquals(lookAheadMessage(2005, 2001, Integer.MAX_VALUE), e.getMessage());
  }
}
