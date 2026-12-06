package com.weatherderivatives.pricer.application.port.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weatherderivatives.pricer.application.port.in.CityData.DataRange;
import com.weatherderivatives.pricer.application.port.in.CityData.UnavailableReason;
import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec 006 amendment F: the {@link CityData} invariants (exactly one of the data range and the
 * reason; non-null fields) and the {@link DataRange} invariants (first &le; last, 1 &le; dayCount
 * &le; days in the span).
 */
class CityDataTest {

  private static final LocalDate JAN1 = LocalDate.of(2001, 1, 1);
  private static final LocalDate JAN3 = LocalDate.of(2001, 1, 3);
  private static final DataRange RANGE = new DataRange(JAN1, JAN3, 3);

  private static void assertMessageContains(Throwable ex, String expected) {
    String msg = ex.getMessage();
    assertTrue(
        msg != null && msg.contains(expected),
        () -> "expected message to contain '" + expected + "' but was: " + msg);
  }

  // --- CityData: exactly one of data and unavailableReason --------------------------------------

  @Test
  void amendmentF_cityData_factories_buildExactlyOneSide() {
    CityData available = CityData.available("london", "GBP", RANGE);
    assertEquals(Optional.of(RANGE), available.data());
    assertEquals(Optional.empty(), available.unavailableReason());
    CityData unavailable = CityData.unavailable("london", "GBP", UnavailableReason.NO_DATA);
    assertEquals(Optional.empty(), unavailable.data());
    assertEquals(Optional.of(UnavailableReason.NO_DATA), unavailable.unavailableReason());
    // ... and the constructor rejects both sides set
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new CityData(
                "london", "GBP", Optional.of(RANGE), Optional.of(UnavailableReason.DATA_ERROR)));
  }

  @Test
  void amendmentF_cityData_bothDataAndReason_illegalArgumentNamingBoth() {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new CityData(
                    "london", "GBP", Optional.of(RANGE), Optional.of(UnavailableReason.NO_DATA)));
    assertMessageContains(ex, "data");
    assertMessageContains(ex, "unavailableReason");
  }

  @Test
  void amendmentF_cityData_neitherDataNorReason_illegalArgumentNamingBoth() {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> new CityData("london", "GBP", Optional.empty(), Optional.empty()));
    assertMessageContains(ex, "data");
    assertMessageContains(ex, "unavailableReason");
  }

  static Stream<Arguments> nullCityDataFields() {
    Optional<DataRange> data = Optional.of(RANGE);
    Optional<UnavailableReason> none = Optional.empty();
    return Stream.of(
        Arguments.of("city", (Executable) () -> new CityData(null, "GBP", data, none)),
        Arguments.of("currency", (Executable) () -> new CityData("london", null, data, none)),
        Arguments.of("data", (Executable) () -> new CityData("london", "GBP", null, none)),
        Arguments.of(
            "unavailableReason", (Executable) () -> new CityData("london", "GBP", data, null)),
        Arguments.of("firstDay", (Executable) () -> new DataRange(null, JAN3, 3)),
        Arguments.of("lastDay", (Executable) () -> new DataRange(JAN1, null, 3)));
  }

  @ParameterizedTest(name = "[{index}] null {0}")
  @MethodSource("nullCityDataFields")
  void amendmentF_cityData_nullField_nullPointerNamingField(String field, Executable build) {
    assertMessageContains(assertThrows(NullPointerException.class, build), field);
  }

  @Test
  void amendmentF_cityData_factoriesWithNullArgument_nullPointer() {
    assertThrows(NullPointerException.class, () -> CityData.available("london", "GBP", null));
    assertThrows(NullPointerException.class, () -> CityData.unavailable("london", "GBP", null));
    assertThrows(NullPointerException.class, () -> CityData.available(null, "GBP", RANGE));
    assertThrows(
        NullPointerException.class,
        () -> CityData.unavailable("london", null, UnavailableReason.NO_DATA));
  }

  // --- DataRange ---------------------------------------------------------------------------------

  @Test
  void amendmentF_dataRange_firstAfterLast_illegalArgumentNamingDates() {
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> new DataRange(JAN3, JAN1, 1));
    assertMessageContains(ex, "2001-01-03");
    assertMessageContains(ex, "2001-01-01");
  }

  @ParameterizedTest(name = "[{index}] dayCount {0}")
  @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
  void amendmentF_dataRange_dayCountBelowOne_illegalArgumentNamingValue(int dayCount) {
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> new DataRange(JAN1, JAN3, dayCount));
    assertMessageContains(ex, "dayCount");
    assertMessageContains(ex, String.valueOf(dayCount));
  }

  @Test
  void amendmentF_dataRange_dayCountAboveSpan_illegalArgument_spanItselfConstructs() {
    // 2001-01-01..2001-01-03 spans 3 days: 3 is the largest valid count
    assertEquals(3, new DataRange(JAN1, JAN3, 3).dayCount());
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> new DataRange(JAN1, JAN3, 4));
    assertMessageContains(ex, "dayCount");
    assertMessageContains(ex, "4");
  }

  @Test
  void amendmentF_dataRange_leapDaySpan_countsFebruary29() {
    // 2024-02-28..2024-03-01 spans 3 days because of 2024-02-29
    LocalDate feb28 = LocalDate.of(2024, 2, 28);
    LocalDate mar1 = LocalDate.of(2024, 3, 1);
    assertEquals(3, new DataRange(feb28, mar1, 3).dayCount());
    assertThrows(IllegalArgumentException.class, () -> new DataRange(feb28, mar1, 4));
  }

  @Test
  void amendmentF_dataRange_singleDay_countOneConstructs_countTwoRejected() {
    assertEquals(1, new DataRange(JAN1, JAN1, 1).dayCount());
    assertThrows(IllegalArgumentException.class, () -> new DataRange(JAN1, JAN1, 2));
  }

  @Test
  void amendmentF_dataRange_fullSpanFixture_10957Constructs_10958Rejected() {
    // 2001-01-01..2030-12-31: 30 × 365 + 7 leap days = 10,957
    LocalDate first = LocalDate.of(2001, 1, 1);
    LocalDate last = LocalDate.of(2030, 12, 31);
    assertEquals(10_957, new DataRange(first, last, 10_957).dayCount());
    assertThrows(IllegalArgumentException.class, () -> new DataRange(first, last, 10_958));
  }
}
