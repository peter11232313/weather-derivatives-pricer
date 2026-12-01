package com.weatherderivatives.pricer.domain.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 008 AC3 (normal CRPS) and AC4 (ensemble CRPS) for {@link Crps}. */
class CrpsTest {

  // --- AC3: normal CRPS ---

  @Test
  void ac3_normalAtMean_knownAnswerFromSpec() {
    // Spec 008 AC3: 40·(2φ(0) − 1/√π) = 40 × 0.2336950 = 9.34780.
    assertEquals(9.34780, Crps.normal(400.0, 40.0, 400.0), 1e-5);
  }

  static Stream<Arguments> normalOffMean() {
    // Hand calculation at z = ±1: (2Φ(1) − 1) + 2φ(1) − 1/√π
    //   = 0.6826894921 + 0.4839414490 − 0.5641895835 = 0.6024413576 (per unit σ).
    return Stream.of(
        Arguments.of("z = 1, unit", 0.0, 1.0, 1.0, 0.6024413576),
        Arguments.of("z = -1, unit", 0.0, 1.0, -1.0, 0.6024413576),
        Arguments.of("z = 1, sigma 40", 400.0, 40.0, 440.0, 40 * 0.6024413576),
        Arguments.of("z = -1, sigma 40", 400.0, 40.0, 360.0, 40 * 0.6024413576));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("normalOffMean")
  void ac3_normalOneSigmaAway_knownAnswerByHand(
      String label, double mu, double sigma, double x, double expected) {
    assertEquals(expected, Crps.normal(mu, sigma, x), 1e-8);
  }

  @ParameterizedTest(name = "[{index}] x = {0}")
  @ValueSource(doubles = {400.0, 412.5, 371.25})
  void ac3_normalSigmaZero_absoluteError(double x) {
    assertEquals(Math.abs(x - 400.0), Crps.normal(400.0, 0.0, x), 0.0);
  }

  // --- AC4: ensemble CRPS ---

  static Stream<Arguments> ensembleKnownAnswers() {
    // Spec 008 AC4: {1,3}, x=2 -> 1 − ½·1 = 0.5; x=5 -> 3 − 0.5 = 2.5; {4}, x=1 -> 3.
    return Stream.of(
        Arguments.of("{1,3}, x=2", new double[] {1, 3}, 2.0, 0.5),
        Arguments.of("{1,3}, x=5", new double[] {1, 3}, 5.0, 2.5),
        Arguments.of("{3,1} unsorted, x=2", new double[] {3, 1}, 2.0, 0.5),
        Arguments.of("{4}, x=1", new double[] {4}, 1.0, 3.0),
        Arguments.of("{4,4,4}, x=4", new double[] {4, 4, 4}, 4.0, 0.0));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("ensembleKnownAnswers")
  void ac4_ensemble_knownAnswerFromSpec(String label, double[] members, double x, double expected) {
    assertEquals(expected, Crps.ensemble(members, x), 1e-12);
  }

  /** Direct O(n²) form, summed row by row: mean|X_i − x| − ½·(1/n²)·Σ_i Σ_j |X_i − X_j|. */
  private static double directEnsemble(double[] members, double x) {
    int n = members.length;
    double first = 0.0;
    for (double m : members) {
      first += Math.abs(m - x);
    }
    double pairs = 0.0;
    for (double a : members) {
      double row = 0.0;
      for (double b : members) {
        row += Math.abs(a - b);
      }
      pairs += row;
    }
    return first / n - 0.5 * pairs / ((double) n * n);
  }

  @ParameterizedTest(name = "[{index}] x = {0}")
  @ValueSource(doubles = {-50.0, 0.0, 123.456, 500.3, 999.9, 1500.0})
  void ac4_sortedForm_equalsDirectDoubleSumOnThousandRandomValues(double x) {
    RandomGenerator rng = RandomGeneratorFactory.of("L64X128MixRandom").create(2008L);
    double[] members = new double[1_000];
    for (int i = 0; i < members.length; i++) {
      members[i] = rng.nextDouble(0.0, 1000.0);
    }
    double expected = directEnsemble(members, x);

    assertEquals(expected, Crps.ensemble(members, x), 1e-9);
  }
}
