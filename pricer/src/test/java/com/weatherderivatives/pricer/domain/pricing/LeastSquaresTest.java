package com.weatherderivatives.pricer.domain.pricing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Spec 007: the QR least-squares solver behind the seasonal-mean fit. */
class LeastSquaresTest {

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  @Test
  void ac1_exactLine_recoversInterceptAndSlope() {
    // y = 1 + 2x at x = 0, 1, 2, 3: an exact fit, so [1, 2] up to rounding (1e-15 x scale 3).
    double[][] x = {{1, 0}, {1, 1}, {1, 2}, {1, 3}};
    double[] y = {1, 3, 5, 7};
    assertArrayEquals(new double[] {1.0, 2.0}, LeastSquares.solve(x, y), 1e-12);
  }

  @Test
  void ac1_overdeterminedLine_givesHandComputedLeastSquares() {
    // (0,0), (1,1), (2,1), (3,2): xbar 1.5, ybar 1, Sxy = 1.5 + 0 + 0 + 1.5 = 3, Sxx = 5
    // -> slope 3/5 = 0.6, intercept 1 - 0.6 x 1.5 = 0.1
    double[][] x = {{1, 0}, {1, 1}, {1, 2}, {1, 3}};
    double[] y = {0, 1, 1, 2};
    assertArrayEquals(new double[] {0.1, 0.6}, LeastSquares.solve(x, y), 1e-12);
  }

  @Test
  void ac1_threeColumns_exactPlane() {
    // y = 2 - x1 + 0.5 x2 on five points
    double[][] x = {{1, 0, 0}, {1, 1, 0}, {1, 0, 1}, {1, 1, 1}, {1, 2, 3}};
    double[] y = new double[x.length];
    for (int i = 0; i < x.length; i++) {
      y[i] = 2 - x[i][1] + 0.5 * x[i][2];
    }
    assertArrayEquals(new double[] {2.0, -1.0, 0.5}, LeastSquares.solve(x, y), 1e-12);
  }

  @Test
  void ac1_collinearColumns_throwsIllegalArgumentNamingCollinear() {
    // third column = 2 x second column
    double[][] x = {{1, 0, 0}, {1, 1, 2}, {1, 2, 4}, {1, 3, 6}};
    double[] y = {1, 2, 3, 4};
    assertMessageContains(
        assertThrows(IllegalArgumentException.class, () -> LeastSquares.solve(x, y)), "collinear");
  }

  @Test
  void ac1_constantColumnTwice_throwsIllegalArgumentNamingCollinear() {
    double[][] x = {{1, 1}, {1, 1}, {1, 1}};
    double[] y = {1, 2, 3};
    assertMessageContains(
        assertThrows(IllegalArgumentException.class, () -> LeastSquares.solve(x, y)), "collinear");
  }
}
