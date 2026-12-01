package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec 008 scope "small public addition": {@link OuSimulation#simulate} returns the sorted path
 * indices and its result is bit for bit {@link OuSimulation#price} (needed by AC1).
 */
class OuSimulationPathsTest {

  private static final LocalDate FIRST_DAY = LocalDate.of(1991, 1, 1);
  private static final LocalDate LAST_DAY = LocalDate.of(2022, 12, 31);

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  /** Harmonic mean with a trend, σ_m = 0.5·m °C, φ = 0.8. */
  private static OuModel model() {
    List<Double> sigmas = new ArrayList<>();
    for (int m = 1; m <= 12; m++) {
      sigmas.add(0.5 * m);
    }
    return new OuModel(
        new SeasonalMean(FIRST_DAY, 10, 0.03, -7, -2, 0.5, 0.3),
        LAST_DAY,
        0.8,
        sigmas,
        new OuFitDiagnostics(11_688, 11_687, OptionalDouble.empty()));
  }

  private static HddContract januaryCall() {
    YearMonth jan = YearMonth.of(2024, 1);
    return HddContract.of(
        ContractType.CALL, jan, jan, 400.0, 20.0, OptionalDouble.empty(), OptionalInt.of(1));
  }

  private static HddContract novMarCappedSwap() {
    return HddContract.of(
        ContractType.SWAP,
        YearMonth.of(2023, 11),
        YearMonth.of(2024, 3),
        1800.0,
        20.0,
        OptionalDouble.of(5_000.0),
        OptionalInt.empty());
  }

  static Stream<Arguments> contracts() {
    return Stream.of(
        Arguments.of("Jan call, 1 dp", januaryCall(), 2024, 1_000),
        Arguments.of("Nov-Mar capped swap, leap Feb", novMarCappedSwap(), 2023, 700),
        Arguments.of("two paths", januaryCall(), 2025, 2));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_simulateResult_equalsPriceBitForBit(
      String label, HddContract contract, int target, int paths) {
    OuSimulationPaths simulated = OuSimulation.simulate(model(), contract, target, paths, 42L);

    // Record equals compares double components with Double.compare: bit for bit except NaN.
    assertEquals(OuSimulation.price(model(), contract, target, paths, 42L), simulated.result());
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_sortedIndices_type7QuantilesEqualResultQuantiles(
      String label, HddContract contract, int target, int paths) {
    OuSimulationPaths simulated = OuSimulation.simulate(model(), contract, target, paths, 7L);
    double[] sorted = simulated.sortedIndexHddDegC();
    OuSimulationResult r = simulated.result();

    assertEquals(r.indexQ05HddDegC(), OuSimulation.quantileType7(sorted, 0.05), "q05");
    assertEquals(r.indexQ50HddDegC(), OuSimulation.quantileType7(sorted, 0.50), "q50");
    assertEquals(r.indexQ95HddDegC(), OuSimulation.quantileType7(sorted, 0.95), "q95");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_sortedIndices_ascendingWithOneEntryPerPath(
      String label, HddContract contract, int target, int paths) {
    double[] sorted =
        OuSimulation.simulate(model(), contract, target, paths, 3L).sortedIndexHddDegC();

    assertEquals(paths, sorted.length);
    for (int i = 1; i < sorted.length; i++) {
      int at = i;
      assertTrue(sorted[i - 1] <= sorted[i], () -> "not ascending at " + at);
    }
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_sortedIndices_returnsFreshCopyEachCall(
      String label, HddContract contract, int target, int paths) {
    OuSimulationPaths simulated = OuSimulation.simulate(model(), contract, target, paths, 3L);
    double[] first = simulated.sortedIndexHddDegC();
    double original = first[0];
    first[0] = -1.0;

    assertEquals(original, simulated.sortedIndexHddDegC()[0]);
  }

  @ParameterizedTest(name = "[{index}] paths {0}")
  @ValueSource(ints = {0, OuSimulation.MAX_PATHS + 1})
  void ac8_simulatePathsOutOfRange_illegalArgumentNamingPaths(int paths) {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () -> OuSimulation.simulate(model(), januaryCall(), 2024, paths, 1L));
    assertMessageContains(e, "paths");
    assertMessageContains(e, String.valueOf(paths));
  }
}
