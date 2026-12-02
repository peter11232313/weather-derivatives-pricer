package com.weatherderivatives.pricer.domain.pricing;

/**
 * Compares the OU simulated index variance with the historical one (spec 006 amendment D). A
 * diagnostic reported with the OU price, not a price itself. {@link #ratio} returns null rather
 * than an empty optional (kept from the API layer it came from; ADR 0006, spec 009b).
 */
public final class OuVarianceRatio {

  /** Lower edge of the band, inclusive. */
  public static final double BAND_LOW = 0.8;

  /** Upper edge of the band, inclusive. */
  public static final double BAND_HIGH = 1.2;

  private OuVarianceRatio() {}

  /**
   * Returns (simSd / histSd)², computed as a squared ratio so tiny sds do not underflow to 0 / 0.
   *
   * @param simSd simulated index standard deviation
   * @param histSd historical index standard deviation
   * @return the variance ratio, or null when {@code histSd} is 0
   */
  public static Double ratio(double simSd, double histSd) {
    if (histSd == 0.0) {
      return null;
    }
    double r = simSd / histSd;
    return r * r;
  }

  /**
   * Returns whether a ratio lies in [{@value #BAND_LOW}, {@value #BAND_HIGH}].
   *
   * @param ratio the variance ratio, or null
   * @return true iff the ratio is present and inside the band
   */
  public static boolean withinBand(Double ratio) {
    return ratio != null && BAND_LOW <= ratio && ratio <= BAND_HIGH;
  }
}
