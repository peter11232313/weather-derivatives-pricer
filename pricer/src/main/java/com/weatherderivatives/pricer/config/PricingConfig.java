package com.weatherderivatives.pricer.config;

import com.weatherderivatives.pricer.adapter.out.file.ParquetTemperatureSource;
import com.weatherderivatives.pricer.application.port.in.ListCitiesUseCase;
import com.weatherderivatives.pricer.application.port.in.PriceContractUseCase;
import com.weatherderivatives.pricer.application.port.in.RunBacktestUseCase;
import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.application.service.ListCitiesService;
import com.weatherderivatives.pricer.application.service.PriceContractService;
import com.weatherderivatives.pricer.application.service.RunBacktestService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the pricer (ADR 0006, rules C1 and D6): the default {@link TemperatureSource} (Parquet
 * files in {@code pricer.data-dir}), the {@link PriceContractUseCase} and the {@link
 * RunBacktestUseCase} and the {@link ListCitiesUseCase}. The only place that knows the concrete
 * classes.
 */
@Configuration
public class PricingConfig {

  /** Created by Spring. */
  public PricingConfig() {}

  /**
   * The default source.
   *
   * @param properties pricer configuration
   * @return a source reading {@code <dataDir>/<city>.parquet} on every call
   */
  @Bean
  public TemperatureSource temperatureSource(PricerProperties properties) {
    return new ParquetTemperatureSource(properties.dataDir());
  }

  /**
   * The use case.
   *
   * @param source where temperatures come from
   * @param properties pricer configuration; its settlement-currency map decides which cities are
   *     priced (spec 006 amendment C)
   * @return the use case
   */
  @Bean
  public PriceContractUseCase priceContractUseCase(
      TemperatureSource source, PricerProperties properties) {
    return new PriceContractService(source, properties.settlementCurrency());
  }

  /**
   * The backtest use case (spec 006 amendment E).
   *
   * @param source where temperatures come from
   * @param properties pricer configuration; its settlement-currency map decides which cities are
   *     backtested
   * @return the use case
   */
  @Bean
  public RunBacktestUseCase runBacktestUseCase(
      TemperatureSource source, PricerProperties properties) {
    return new RunBacktestService(source, properties.settlementCurrency());
  }

  /**
   * The list-cities use case (spec 006 amendment F).
   *
   * @param source where temperatures come from
   * @param properties pricer configuration; its settlement-currency map decides which cities are
   *     listed
   * @return the use case
   */
  @Bean
  public ListCitiesUseCase listCitiesUseCase(
      TemperatureSource source, PricerProperties properties) {
    return new ListCitiesService(source, properties.settlementCurrency());
  }
}
