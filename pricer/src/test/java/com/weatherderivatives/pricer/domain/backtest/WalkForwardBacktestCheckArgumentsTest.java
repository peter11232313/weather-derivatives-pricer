package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Spec 006 amendment E, decision 3: {@link WalkForwardBacktest#checkArguments} holds {@code run}'s
 * data-free argument checks with the same messages, so the API can report them before any load.
 */
class WalkForwardBacktestCheckArgumentsTest {

  private static final HddContract JAN = BacktestFixtures.januaryCall();

  /** No days: {@code run} must fail on its arguments before it reads any. */
  private static final DailyTemps NO_DAYS = DailyTemps.of(List.of());

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  @Test
  void amendmentE_ac5_firstTargetAfterLastTarget_sameMessageAsRun() {
    IllegalArgumentException fromRun =
        assertThrows(
            IllegalArgumentException.class,
            () -> WalkForwardBacktest.run(JAN, NO_DAYS, 2001, 2012, 2011, null));

    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () -> WalkForwardBacktest.checkArguments(JAN, 2001, 2012, 2011));

    assertEquals(fromRun.getMessage(), e.getMessage());
    assertEquals("firstTargetSeasonYear 2012 is after lastTargetSeasonYear 2011", e.getMessage());
  }

  @Test
  void amendmentE_ac5_nineTrainingSeasons_sameMessageAsRun() {
    IllegalArgumentException fromRun =
        assertThrows(
            IllegalArgumentException.class,
            () -> WalkForwardBacktest.run(JAN, NO_DAYS, 2001, 2010, 2012, null));

    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () -> WalkForwardBacktest.checkArguments(JAN, 2001, 2010, 2012));

    assertEquals(fromRun.getMessage(), e.getMessage());
    assertEquals(
        "firstTargetSeasonYear 2010 needs at least 10 training seasons from firstSeasonYear 2001"
            + " but has 9",
        e.getMessage());
  }

  @Test
  void amendmentE_ac5_firstSeasonOutsideDateRange_illegalArgumentNamingFirstSeasonYear() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                WalkForwardBacktest.checkArguments(
                    JAN, -1_000_000_000, -999_999_990, -999_999_990));

    assertMessageContains(e, "firstSeasonYear -1000000000");
    assertMessageContains(e, "outside the supported date range");
  }

  @Test
  void amendmentE_ac5_lastTargetOutsideDateRange_illegalArgumentNamingLastTargetSeasonYear() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () -> WalkForwardBacktest.checkArguments(JAN, 2001, 2011, 1_000_000_000));

    assertMessageContains(e, "lastTargetSeasonYear 1000000000");
    assertMessageContains(e, "outside the supported date range");
  }

  @Test
  void amendmentE_ac5_exactlyTenTrainingSeasons_noException() {
    assertDoesNotThrow(() -> WalkForwardBacktest.checkArguments(JAN, 2001, 2011, 2011));
  }

  @Test
  void amendmentE_ac5_nullContract_nullPointerNamingContract() {
    NullPointerException e =
        assertThrows(
            NullPointerException.class,
            () -> WalkForwardBacktest.checkArguments(null, 2001, 2011, 2014));

    assertMessageContains(e, "contract");
  }
}
