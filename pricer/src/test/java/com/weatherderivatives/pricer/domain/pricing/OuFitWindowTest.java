package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.time.LocalDate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Spec 009b AC2: the OU fit window's known answers. Every expected date is the spec's own worked
 * value: the calendar years {@code first-01-01..last-12-31}, trimmed to start the day after the
 * target's accrual end when a hindcast season ends inside the window.
 */
class OuFitWindowTest {

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  static Stream<Arguments> londonKnownAnswers() {
    HddContract jan = BacktestFixtures.januaryCall();
    HddContract novMar = BacktestFixtures.novMarCall();
    return Stream.of(
        // walk-forward target after the window: the full calendar years
        Arguments.of("Jan call, target 2024", jan, 2024, "1991-01-01", "2023-12-31"),
        Arguments.of("Nov-Mar, target 2024", novMar, 2024, "1991-01-01", "2023-12-31"),
        // hindcast season 1990 = Nov 1990..Mar 1991: accrual ends 1991-03-31, inside the window
        Arguments.of("Nov-Mar, target 1990", novMar, 1990, "1991-04-01", "2023-12-31"),
        // hindcast Jan 1990: accrual ends 1990-01-31, before the window, so no trim
        Arguments.of("Jan call, target 1990", jan, 1990, "1991-01-01", "2023-12-31"),
        // hindcast season 1989 = Nov 1989..Mar 1990: ends before the window, so no trim
        Arguments.of("Nov-Mar, target 1989", novMar, 1989, "1991-01-01", "2023-12-31"));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("londonKnownAnswers")
  void ac2_london1991to2023_knownFitWindow(
      String label, HddContract contract, int target, String firstDay, String lastDay) {
    OuFitWindow window = OuFitWindow.of(contract, 1991, 2023, target);

    assertEquals(LocalDate.parse(firstDay), window.firstDay(), label);
    assertEquals(LocalDate.parse(lastDay), window.lastDay(), label);
  }

  static IntStream backtestTargets() {
    return IntStream.rangeClosed(2001, 2024);
  }

  @ParameterizedTest(name = "[{index}] target {0}")
  @MethodSource("backtestTargets")
  void ac2_backtestShape_lastIsTargetMinusOne_firstJanToPreviousDec31(int y) {
    // WalkForwardBacktest's window before 009b: first-01-01..(y - 1)-12-31
    OuFitWindow window = OuFitWindow.of(BacktestFixtures.januaryCall(), 1991, y - 1, y);

    assertEquals(LocalDate.of(1991, 1, 1), window.firstDay());
    assertEquals(LocalDate.of(y - 1, 12, 31), window.lastDay());
  }

  @Test
  void ac2_firstAfterLast_illegalArgument() {
    HddContract jan = BacktestFixtures.januaryCall();

    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> OuFitWindow.of(jan, 2010, 2001, 2011));

    assertMessageContains(e, "2010");
    assertMessageContains(e, "2001");
  }
}
