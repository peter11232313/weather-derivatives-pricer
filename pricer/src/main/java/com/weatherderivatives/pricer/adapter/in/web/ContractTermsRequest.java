package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import java.time.YearMonth;

/**
 * The contract terms a request body carries, shared by {@code POST /price} and {@code POST
 * /backtest} (spec 006 amendment E). Boxed types so a missing field is detected, not read as 0.
 */
interface ContractTermsRequest {

  /**
   * City name.
   *
   * @return the city, or null when absent
   */
  String city();

  /**
   * Contract type.
   *
   * @return call, put or swap, or null when absent
   */
  ContractType type();

  /**
   * First accrual month.
   *
   * @return the month, or null when absent
   */
  YearMonth firstMonth();

  /**
   * Last accrual month.
   *
   * @return the month, or null when absent
   */
  YearMonth lastMonth();

  /**
   * Strike, °C·day.
   *
   * @return the strike, or null when absent
   */
  Double strikeHddDegC();

  /**
   * GBP per index point.
   *
   * @return the tick, or null when absent
   */
  Double tickGbpPerDegC();

  /**
   * Cap in GBP.
   *
   * @return the cap, or null for uncapped
   */
  Double capGbp();

  /**
   * Daily HDD rounding.
   *
   * @return decimals, or null for full precision
   */
  Integer dailyHddDecimals();

  /**
   * Base temperature, °C.
   *
   * @return the base, or null for 18
   */
  Double baseC();
}
