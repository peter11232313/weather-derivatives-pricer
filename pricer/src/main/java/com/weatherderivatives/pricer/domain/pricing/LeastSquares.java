package com.weatherderivatives.pricer.domain.pricing;

import java.util.Objects;

/**
 * Ordinary least squares by Householder QR (spec 007: the seasonal-mean fit).
 *
 * <p>QR works on the design matrix itself, so its rounding error grows with the condition number
 * κ(X), not with κ(X)² as the normal equations' would.
 */
final class LeastSquares {

  /** A diagonal entry of R at most this fraction of the largest one marks a dependent column. */
  static final double RANK_TOLERANCE = 1e-12;

  private LeastSquares() {}

  /**
   * Returns β minimising {@code ||y − Xβ||²}.
   *
   * @param x design matrix, {@code n} rows of {@code p} finite values, {@code n ≥ p ≥ 1}
   * @param y observations, length {@code n}, finite
   * @return the coefficients, length {@code p}
   * @throws NullPointerException if an argument or row is null
   * @throws IllegalArgumentException if the shapes do not match, a value is not finite, or the
   *     columns are collinear (the message says "collinear" and names the column)
   */
  static double[] solve(double[][] x, double[] y) {
    Objects.requireNonNull(x, "x");
    Objects.requireNonNull(y, "y");
    int n = x.length;
    if (n == 0 || y.length != n) {
      throw new IllegalArgumentException(
          "x has " + n + " rows but y has " + y.length + " values; both must be equal and > 0");
    }
    int p = Objects.requireNonNull(x[0], "x row").length;
    if (p == 0 || n < p) {
      throw new IllegalArgumentException(
          "need at least as many rows as columns (> 0) but x is " + n + " x " + p);
    }
    double[][] a = new double[n][];
    for (int i = 0; i < n; i++) {
      double[] row = Objects.requireNonNull(x[i], "x row");
      if (row.length != p) {
        throw new IllegalArgumentException(
            "x row " + i + " has " + row.length + " columns, expected " + p);
      }
      for (double v : row) {
        requireFinite(v, "x row " + i);
      }
      requireFinite(y[i], "y[" + i + "]");
      a[i] = row.clone();
    }
    double[] b = y.clone();

    double[] diag = new double[p];
    double[] v = new double[n];
    for (int k = 0; k < p; k++) {
      double normSq = 0.0;
      for (int i = k; i < n; i++) {
        normSq += a[i][k] * a[i][k];
      }
      double norm = Math.sqrt(normSq);
      if (norm == 0.0) {
        diag[k] = 0.0;
        continue;
      }
      // Householder vector v = a_k − α e_k, with α of opposite sign to a_kk to avoid cancellation.
      double alpha = a[k][k] >= 0 ? -norm : norm;
      for (int i = k; i < n; i++) {
        v[i] = a[i][k];
      }
      v[k] -= alpha;
      double vNormSq = 0.0;
      for (int i = k; i < n; i++) {
        vNormSq += v[i] * v[i];
      }
      for (int j = k + 1; j < p; j++) {
        double dot = 0.0;
        for (int i = k; i < n; i++) {
          dot += v[i] * a[i][j];
        }
        double f = 2.0 * dot / vNormSq;
        for (int i = k; i < n; i++) {
          a[i][j] -= f * v[i];
        }
      }
      double dot = 0.0;
      for (int i = k; i < n; i++) {
        dot += v[i] * b[i];
      }
      double f = 2.0 * dot / vNormSq;
      for (int i = k; i < n; i++) {
        b[i] -= f * v[i];
      }
      diag[k] = alpha;
    }

    double maxDiag = 0.0;
    for (double d : diag) {
      maxDiag = Math.max(maxDiag, Math.abs(d));
    }
    for (int k = 0; k < p; k++) {
      if (!(Math.abs(diag[k]) > RANK_TOLERANCE * maxDiag)) {
        throw new IllegalArgumentException(
            "design columns are collinear: column " + k + " depends on the columns before it");
      }
    }

    double[] beta = new double[p];
    for (int k = p - 1; k >= 0; k--) {
      double s = b[k];
      for (int j = k + 1; j < p; j++) {
        s -= a[k][j] * beta[j];
      }
      beta[k] = s / diag[k];
    }
    return beta;
  }

  private static void requireFinite(double value, String name) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(name + " must be finite but was " + value);
    }
  }
}
