package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.domain.pricing.NormalDistribution;
import java.util.Arrays;

/**
 * Continuous ranked probability score (Gneiting & Raftery 2007): {@code ∫ (F(t) − 1{t ≥ x})² dt},
 * in the units of the forecast variable. 0 for a perfect point forecast; lower is better.
 */
final class Crps {

  /** {@code 1 / √π}. */
  private static final double INV_SQRT_PI = 0.5641895835477563;

  private Crps() {}

  /**
   * CRPS of a normal forecast N(μ, σ²) at {@code x}: {@code σ[z(2Φ(z) − 1) + 2φ(z) − 1/√π]}, {@code
   * z = (x − μ)/σ}; {@code |x − μ|} when σ = 0.
   */
  static double normal(double mu, double sigma, double x) {
    if (sigma == 0.0) {
      return Math.abs(x - mu);
    }
    double z = (x - mu) / sigma;
    return sigma
        * (z * (2 * NormalDistribution.cdf(z) - 1) + 2 * NormalDistribution.pdf(z) - INV_SQRT_PI);
  }

  /**
   * CRPS of the empirical distribution of {@code members} at {@code x}: {@code mean|X_i − x| − ½
   * mean_{i,j}|X_i − X_j|} (the n² form, the exact CRPS of the ensemble as a distribution). Uses
   * the sorted identity {@code Σ_{i,j}|X_i − X_j| = 2 Σ_i (2i − n − 1) X_(i)}, i = 1..n, so it is
   * O(n log n). Clamped at 0 against rounding; the argument is not modified.
   */
  static double ensemble(double[] members, double x) {
    double[] sorted = members.clone();
    Arrays.sort(sorted);
    int n = sorted.length;
    double absToX = 0.0;
    double spread = 0.0;
    for (int i = 0; i < n; i++) {
      absToX += Math.abs(sorted[i] - x);
      spread += (2.0 * (i + 1) - n - 1) * sorted[i];
    }
    double nn = (double) n * n;
    return Math.max(0.0, absToX / n - spread / nn);
  }
}
