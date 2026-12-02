package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.index.HddIndex;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Builds the {@link HddContract} from a request's terms, with the format checks of spec 006 in its
 * order: {@code city}, {@code type}, {@code firstMonth}, {@code lastMonth}, {@code strikeHddDegC},
 * {@code tickGbpPerDegC} required, then the library's term checks. Shared by the web mappers.
 */
final class ContractTermsMapper {

  private ContractTermsMapper() {}

  /**
   * Builds the contract.
   *
   * @param r the request's terms
   * @return the contract
   * @throws InvalidRequestException if a required field is missing (names it) or a term is invalid
   *     (the library's message names the field)
   */
  static HddContract contract(ContractTermsRequest r) {
    required(r.city(), "city");
    ContractType type = required(r.type(), "type");
    YearMonth firstMonth = required(r.firstMonth(), "firstMonth");
    YearMonth lastMonth = required(r.lastMonth(), "lastMonth");
    double strike = required(r.strikeHddDegC(), "strikeHddDegC");
    double tick = required(r.tickGbpPerDegC(), "tickGbpPerDegC");
    try {
      return new HddContract(
          type,
          firstMonth,
          lastMonth,
          r.baseC() == null ? HddIndex.DEFAULT_BASE_C : r.baseC(),
          strike,
          tick,
          r.capGbp() == null ? OptionalDouble.empty() : OptionalDouble.of(r.capGbp()),
          r.dailyHddDecimals() == null
              ? OptionalInt.empty()
              : OptionalInt.of(r.dailyHddDecimals()));
    } catch (IllegalArgumentException | DateTimeException e) {
      throw new InvalidRequestException(e.getMessage(), e);
    }
  }

  /**
   * Returns a required field's value.
   *
   * @param value the value, or null when absent
   * @param field the field name for the message
   * @param <T> the field type
   * @return the value
   * @throws InvalidRequestException if the value is null ("missing required field: <field>")
   */
  static <T> T required(T value, String field) {
    if (value == null) {
      throw new InvalidRequestException("missing required field: " + field);
    }
    return value;
  }
}
