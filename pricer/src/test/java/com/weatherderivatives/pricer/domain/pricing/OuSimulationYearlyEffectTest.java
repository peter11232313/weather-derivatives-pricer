package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.contract.SettlementIndex;
import com.weatherderivatives.pricer.domain.index.DailyTemp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 007 amendment A, AC4 to AC6: {@link OuSimulation} with an {@link OuYearlyEffect}. */
class OuSimulationYearlyEffectTest {

  private static final LocalDate FIRST_DAY = LocalDate.of(1991, 1, 1);
  private static final LocalDate LAST_DAY = LocalDate.of(2022, 12, 31);
  private static final OuFitDiagnostics DIAGNOSTICS =
      new OuFitDiagnostics(11_688, 11_687, OptionalDouble.empty());

  private static OuModel model(SeasonalMean seasonal, double phi, double sigmaC) {
    return new OuModel(seasonal, LAST_DAY, phi, Collections.nCopies(12, sigmaC), DIAGNOSTICS);
  }

  private static SeasonalMean constantMean(double tempC) {
    return new SeasonalMean(FIRST_DAY, tempC, 0, 0, 0, 0, 0);
  }

  /** S = 10 + 0.03y − 7 cos − 2 sin + 0.5 cos2 + 0.3 sin2. */
  private static SeasonalMean harmonicMean() {
    return new SeasonalMean(FIRST_DAY, 10, 0.03, -7, -2, 0.5, 0.3);
  }

  /** An effect with only σ_U set; the other components do not change the simulation. */
  private static OuYearlyEffect effect(double sigmaUC) {
    return new OuYearlyEffect(sigmaUC, 20, OptionalDouble.of(1.5), OptionalDouble.of(0.5));
  }

  private static HddContract januaryCall() {
    YearMonth jan = YearMonth.of(2024, 1);
    return HddContract.of(
        ContractType.CALL, jan, jan, 400.0, 20.0, OptionalDouble.empty(), OptionalInt.empty());
  }

  private static HddContract novMarCappedSwap() {
    return HddContract.of(
        ContractType.SWAP,
        YearMonth.of(2023, 11),
        YearMonth.of(2024, 3),
        1800.0,
        20.0,
        OptionalDouble.of(5_000.0),
        OptionalInt.of(1));
  }

  // --- AC4: σ_U = 0 is today's model ---

  static Stream<Arguments> zeroEffects() {
    return Stream.of(
        Arguments.of("Jan call, NONE", januaryCall(), OuYearlyEffect.NONE),
        Arguments.of("Jan call, sigmaU 0 with 20 seasons", januaryCall(), effect(0.0)),
        Arguments.of("Nov-Mar capped swap, NONE", novMarCappedSwap(), OuYearlyEffect.NONE),
        Arguments.of("Nov-Mar capped swap, sigmaU 0", novMarCappedSwap(), effect(0.0)));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("zeroEffects")
  void amendmentA_ac4_sigmaUZero_bitIdenticalToSimulateWithoutEffect(
      String label, HddContract c, OuYearlyEffect zero) {
    OuModel m = model(harmonicMean(), 0.8, 2.0);
    int target = c.firstMonth().getYear();

    OuSimulationPaths with = OuSimulation.simulate(m, c, target, 2_000, 42L, zero);
    OuSimulationPaths without = OuSimulation.simulate(m, c, target, 2_000, 42L);

    assertEquals(without.result(), with.result(), "every result field (Double.compare)");
    assertArrayEquals(without.sortedIndexHddDegC(), with.sortedIndexHddDegC());
    assertEquals(
        OuSimulation.price(m, c, target, 2_000, 42L),
        OuSimulation.price(m, c, target, 2_000, 42L, zero));
  }

  // --- AC5: U applied per path ---

  private static final int AC5_PATHS = 100_000;

  /**
   * Asserts the simulated index mean and sd are within 4 Monte Carlo standard errors of the truth.
   * SE(mean) = sd/√N; SE(sd) ≈ √((μ4 − σ⁴)/(4σ²N)), μ4 the central fourth moment.
   */
  private static void assertMeanAndSd(
      OuSimulationResult r, double mean, double sd, double centralFourth) {
    double seMean = sd / Math.sqrt(AC5_PATHS);
    double seSd = Math.sqrt((centralFourth - Math.pow(sd, 4)) / (4 * sd * sd * AC5_PATHS));
    assertTrue(
        Math.abs(r.meanIndexHddDegC() - mean) <= 4 * seMean,
        () -> "mean " + r.meanIndexHddDegC() + " vs " + mean + " ± 4·" + seMean);
    assertTrue(
        Math.abs(r.sdIndexHddDegC() - sd) <= 4 * seSd,
        () -> "sd " + r.sdIndexHddDegC() + " vs " + sd + " ± 4·" + seSd);
  }

  @Test
  void amendmentA_ac5_noiseFreeS5January_indexMean403Sd31() {
    // T = 5 + U every January day, base 18: index = 31·(13 − U) (U > 13 has probability ~1e-38),
    // so mean 31·13 = 403, sd 31·σ_U = 31; normal, μ4 = 3σ⁴.
    OuModel m = model(constantMean(5.0), 0.0, 0.0);

    OuSimulationResult r =
        OuSimulation.price(m, januaryCall(), 2024, AC5_PATHS, 2_024L, effect(1.0));

    assertEquals(31, r.accrualDays());
    assertMeanAndSd(r, 403.0, 31.0, 3 * Math.pow(31.0, 4));
  }

  @Test
  void amendmentA_ac5_noiseFreeS18January_meanShiftsThroughHddKinkOnly() {
    // T = 18 + U, base 18: index = 31·max(0, −U) = 31·Y, Y = max(0, Z) by symmetry.
    // E[Y] = m = 1/√(2π), E[Y²] = 1/2, E[Y³] = 2m, E[Y⁴] = 3/2;
    // Var Y = 1/2 − m², μ4(Y) = 3/2 − 4m·2m + 6m²·(1/2) − 3m⁴ = 3/2 − 5m² − 3m⁴.
    OuModel m = model(constantMean(18.0), 0.0, 0.0);
    double mm = 1 / Math.sqrt(2 * Math.PI);
    double sdY = Math.sqrt(0.5 - mm * mm);
    double mu4Y = 1.5 - 5 * mm * mm - 3 * Math.pow(mm, 4);

    OuSimulationResult r =
        OuSimulation.price(m, januaryCall(), 2024, AC5_PATHS, 2_025L, effect(1.0));

    assertMeanAndSd(r, 31 * mm, 31 * sdY, Math.pow(31, 4) * mu4Y);
  }

  // --- AC6: reproducible, U from the ~seed generator ---

  @Test
  void amendmentA_ac6_sameSeedBitIdentical_differentSeedDifferentPayoff() {
    // σ = 0: only U moves the paths, so a different payoff proves U is drawn from the seed.
    OuModel m = model(constantMean(5.0), 0.0, 0.0);
    HddContract c = januaryCall();

    OuSimulationPaths a = OuSimulation.simulate(m, c, 2024, 500, 7L, effect(1.0));
    OuSimulationPaths b = OuSimulation.simulate(m, c, 2024, 500, 7L, effect(1.0));
    OuSimulationResult other = OuSimulation.price(m, c, 2024, 500, 8L, effect(1.0));

    assertEquals(a.result(), b.result());
    assertArrayEquals(a.sortedIndexHddDegC(), b.sortedIndexHddDegC());
    assertNotEquals(a.result().expectedPayoffGbp(), other.expectedPayoffGbp());
  }

  static Stream<Arguments> rebuildCases() {
    return Stream.of(
        Arguments.of("Jan call, seed 42", januaryCall(), 42L),
        Arguments.of("Nov-Mar capped swap 1dp, seed -3", novMarCappedSwap(), -3L));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("rebuildCases")
  void amendmentA_ac6_sigmaZero_indicesEqualRebuiltFromNotSeedGenerator(
      String label, HddContract c, long seed) {
    // σ = 0, φ = 0: X ≡ 0, so path p is T = S(d) + σ_U·z_p, z_p the p-th draw of a
    // L64X128MixRandom seeded with ~seed (spec 007 amendment A, Scope, Simulation).
    double sigmaUC = 1.3;
    int paths = 200;
    OuModel m = model(harmonicMean(), 0.0, 0.0);
    int target = c.firstMonth().getYear();
    HddContract season = c.forSeason(target);

    OuSimulationPaths sim = OuSimulation.simulate(m, c, target, paths, seed, effect(sigmaUC));

    RandomGenerator uRng = RandomGeneratorFactory.of("L64X128MixRandom").create(~seed);
    double[] expected = new double[paths];
    for (int p = 0; p < paths; p++) {
      double u = sigmaUC * uRng.nextGaussian();
      List<DailyTemp> days = new ArrayList<>();
      for (LocalDate d = season.accrualStart();
          !d.isAfter(season.accrualEndInclusive());
          d = d.plusDays(1)) {
        double t = m.seasonal().meanTempC(d) + u;
        days.add(new DailyTemp(d, t, t));
      }
      expected[p] = SettlementIndex.indexHddDegC(season, days);
    }
    Arrays.sort(expected);
    assertArrayEquals(expected, sim.sortedIndexHddDegC());
  }
}
