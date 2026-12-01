package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * Spec 008 AC6: sanity check on 60 years simulated from a known OU model with no trend.
 *
 * <p>The seeds below ({@link #DATA_SEED} for the history, {@link #OU_SEED} for the backtest) were
 * fixed before the first run. <b>If this test fails, escalate; do not change the seeds.</b>
 */
class WalkForwardBacktestSanityTest {

  /** Seed of the simulated 1960–2019 history; fixed before the first run. */
  private static final long DATA_SEED = 19_600_101L;

  /**
   * OU seed passed to the backtest (each target uses {@code OU_SEED + y}); fixed before the run.
   */
  private static final long OU_SEED = 20_080_601L;

  private static final int TARGETS = 40;

  @Test
  void ac6_simulatedOuHistory40Targets_ouCoverageNear90AndIndexUnbiased() {
    DailyTemps temps =
        DailyTemps.of(
            BacktestFixtures.simulatedDays(
                LocalDate.of(1960, 1, 1), LocalDate.of(2019, 12, 31), DATA_SEED));

    BacktestResult result =
        WalkForwardBacktest.run(
            BacktestFixtures.januaryCall(),
            temps,
            1960,
            1980,
            2019,
            new OuSettings(2_000, OU_SEED));
    MethodSummary ou = result.summaries().get(Method.OU);

    assertEquals(TARGETS, ou.targetCount());
    // Spec 008 AC6: 0.90 ± 3·√(0.9·0.1/40) = 0.90 ± 0.1423, i.e. about 0.758 to 1.0.
    double lower = 0.90 - 3 * Math.sqrt(0.9 * 0.1 / TARGETS);
    assertTrue(
        ou.coverage90() >= lower && ou.coverage90() <= 1.0,
        () -> "OU 90% coverage " + ou.coverage90() + " outside [" + lower + ", 1]");
    double se = ou.indexBiasStdErrorHddDegC().orElseThrow();
    assertTrue(
        Math.abs(ou.indexBiasHddDegC()) <= 3 * se,
        () -> "OU index bias " + ou.indexBiasHddDegC() + " beyond 3 standard errors (" + se + ")");
  }
}
