package com.weatherderivatives.pricer.application.port.in;

import com.weatherderivatives.pricer.domain.pricing.DetrendedBurnResult;
import com.weatherderivatives.pricer.domain.pricing.IndexDistributionResult;
import com.weatherderivatives.pricer.domain.pricing.OuModel;
import com.weatherderivatives.pricer.domain.pricing.OuSimulationResult;
import com.weatherderivatives.pricer.domain.pricing.OuYearlyEffect;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Output of {@link PriceContractUseCase}, in domain types (no web DTOs).
 *
 * @param city the priced city
 * @param currency the city's settlement currency
 * @param plain burn and normal results over the season window (the burn is inside)
 * @param detrended detrended results; present when a target season was given
 * @param ou OU simulation price; present when OU options were given
 */
public record PriceContractResult(
    String city,
    String currency,
    IndexDistributionResult plain,
    Optional<Detrended> detrended,
    Optional<Ou> ou) {

  /**
   * Checks for nulls.
   *
   * @throws NullPointerException if a component is null (names it)
   */
  public PriceContractResult {
    Objects.requireNonNull(city, "city");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(plain, "plain");
    Objects.requireNonNull(detrended, "detrended");
    Objects.requireNonNull(ou, "ou");
  }

  /**
   * Detrended results for the target season.
   *
   * @param burn the detrended burn
   * @param normal the detrended normal index distribution
   */
  public record Detrended(DetrendedBurnResult burn, IndexDistributionResult normal) {

    /**
     * Checks for nulls.
     *
     * @throws NullPointerException if a component is null (names it)
     */
    public Detrended {
      Objects.requireNonNull(burn, "burn");
      Objects.requireNonNull(normal, "normal");
    }
  }

  /**
   * OU simulation price and its diagnostics.
   *
   * @param model the fitted model
   * @param yearlyEffect the yearly random effect used (spec 007 amendment A)
   * @param simulation the simulation result
   * @param varianceRatio simulated over detrended-normal index variance; empty when the historical
   *     sd is 0
   * @param varianceRatioWithinBand whether the ratio lies in the 0.8..1.2 band
   */
  public record Ou(
      OuModel model,
      OuYearlyEffect yearlyEffect,
      OuSimulationResult simulation,
      OptionalDouble varianceRatio,
      boolean varianceRatioWithinBand) {

    /**
     * Checks for nulls.
     *
     * @throws NullPointerException if a reference component is null (names it)
     */
    public Ou {
      Objects.requireNonNull(model, "model");
      Objects.requireNonNull(yearlyEffect, "yearlyEffect");
      Objects.requireNonNull(simulation, "simulation");
      Objects.requireNonNull(varianceRatio, "varianceRatio");
    }
  }
}
