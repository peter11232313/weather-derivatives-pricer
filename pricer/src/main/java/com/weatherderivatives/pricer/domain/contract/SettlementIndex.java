package com.weatherderivatives.pricer.domain.contract;

import com.weatherderivatives.pricer.domain.index.DailyTemp;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import com.weatherderivatives.pricer.domain.index.HddIndex;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The settlement index of an HDD contract (spec 003). */
public final class SettlementIndex {

  private static final BigDecimal TWO = BigDecimal.valueOf(2);

  private SettlementIndex() {}

  /**
   * Computes the contract's cumulative HDD index over its accrual period.
   *
   * <p>Without {@code dailyHddDecimals} this is exactly {@link HddIndex#cumulativeHddDegC} over
   * {@code accrualStart()..accrualEndInclusive()} at the contract's base. With {@code d} decimals,
   * each daily HDD is computed exactly in decimal, {@code max(0, base − (tmax + tmin) / 2)} on the
   * shortest decimal forms of the stored values ({@link BigDecimal#valueOf(double)}), rounded
   * half-up to {@code d} decimals and summed exactly; the total is therefore already at {@code d}
   * decimals and is returned as the nearest double.
   *
   * <p>Computing in decimal keeps exact ties exact: Tmax 6.9, Tmin 1.8 gives HDD 13.65, which
   * rounds to 13.7, whereas the binary double {@code 13.649999999999999} would round to 13.6. Exact
   * ties only arise when temperatures are stored at the settlement's own precision (e.g. 0.1 °C);
   * unrounded ERA5 values or widened float32 values almost never hit one.
   *
   * @param contract the contract terms
   * @param temps daily temperatures covering the accrual period
   * @return the index in °C·day
   * @throws NullPointerException if an argument is null
   * @throws com.weatherderivatives.pricer.domain.exception.TemperatureDataException if a day in the
   *     accrual period is missing (names the date)
   */
  public static double indexHddDegC(HddContract contract, DailyTemps temps) {
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(temps, "temps");
    LocalDate end = contract.accrualEndInclusive();
    List<DailyTemp> accrualDays = new ArrayList<>(accrualDayCount(contract));
    for (LocalDate date = contract.accrualStart(); !date.isAfter(end); date = date.plusDays(1)) {
      accrualDays.add(temps.get(date));
    }
    return indexHddDegC(contract, accrualDays);
  }

  /**
   * Computes the contract's cumulative HDD index from the accrual days themselves (spec 007: a
   * simulated path). Same rules, and bit for bit the same result, as {@link
   * #indexHddDegC(HddContract, DailyTemps)} on a series holding these days.
   *
   * @param contract the contract terms
   * @param accrualDays one entry per accrual day, in date order from {@code accrualStart()} to
   *     {@code accrualEndInclusive()}
   * @return the index in °C·day
   * @throws NullPointerException if an argument or element is null
   * @throws IllegalArgumentException if the list has the wrong number of days (names both counts)
   *     or an entry's date is not the accrual day at its position (names that accrual day)
   */
  public static double indexHddDegC(HddContract contract, List<DailyTemp> accrualDays) {
    Objects.requireNonNull(contract, "contract");
    Objects.requireNonNull(accrualDays, "accrualDays");
    int expectedDays = accrualDayCount(contract);
    if (accrualDays.size() != expectedDays) {
      throw new IllegalArgumentException(
          "accrualDays has "
              + accrualDays.size()
              + " entries but the accrual period "
              + contract.accrualStart()
              + ".."
              + contract.accrualEndInclusive()
              + " has "
              + expectedDays
              + " days");
    }
    LocalDate date = contract.accrualStart();
    for (DailyTemp day : accrualDays) {
      Objects.requireNonNull(day, "accrualDays element");
      if (!day.date().equals(date)) {
        throw new IllegalArgumentException(
            "accrualDays entry for accrual day " + date + " has date " + day.date());
      }
      date = date.plusDays(1);
    }
    double baseC = contract.baseC();
    if (contract.dailyHddDecimals().isEmpty()) {
      // Same summation (DoubleStream.sum) and daily formula as HddIndex.cumulativeHddDegC.
      return accrualDays.stream().mapToDouble(day -> Math.max(0.0, baseC - day.meanTempC())).sum();
    }
    int decimals = contract.dailyHddDecimals().getAsInt();
    BigDecimal exactBaseC = BigDecimal.valueOf(baseC);
    BigDecimal total = BigDecimal.ZERO.setScale(decimals);
    for (DailyTemp day : accrualDays) {
      total =
          total.add(exactDailyHddDegC(day, exactBaseC).setScale(decimals, RoundingMode.HALF_UP));
    }
    return total.doubleValue();
  }

  private static int accrualDayCount(HddContract contract) {
    return Math.toIntExact(
        ChronoUnit.DAYS.between(contract.accrualStart(), contract.accrualEndInclusive()) + 1);
  }

  /** {@code max(0, base − (tmax + tmin) / 2)} in exact decimal arithmetic. */
  private static BigDecimal exactDailyHddDegC(DailyTemp day, BigDecimal baseC) {
    // Tmax = Tmin (every simulated day, spec 007): (v + v) / 2 = v exactly, so skip the second
    // conversion, the addition and the division.
    BigDecimal meanTempC =
        day.tmaxC() == day.tminC()
            ? BigDecimal.valueOf(day.tmaxC())
            : BigDecimal.valueOf(day.tmaxC()).add(BigDecimal.valueOf(day.tminC())).divide(TWO);
    return baseC.subtract(meanTempC).max(BigDecimal.ZERO);
  }
}
