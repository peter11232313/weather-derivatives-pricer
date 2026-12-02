package com.weatherderivatives.pricer.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.weatherderivatives.pricer.application.port.out.TemperatureSource;
import com.weatherderivatives.pricer.config.PricerProperties;
import com.weatherderivatives.pricer.domain.backtest.BacktestFixtures;
import com.weatherderivatives.pricer.domain.backtest.BacktestResult;
import com.weatherderivatives.pricer.domain.backtest.Forecast;
import com.weatherderivatives.pricer.domain.backtest.Method;
import com.weatherderivatives.pricer.domain.backtest.OuSettings;
import com.weatherderivatives.pricer.domain.backtest.TargetOutcome;
import com.weatherderivatives.pricer.domain.backtest.WalkForwardBacktest;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Spec 008 scope "the inputs match POST /price" (AC1): for each target y, the price path ({@link
 * ApiTestSupport#price}) with {@code firstSeasonYear..y − 1}, target y and {@code ou(paths, seed +
 * y)} gives the same numbers as the backtest's forecast for y, for all five methods.
 */
class PriceServiceBacktestTest {

  private static final PricerProperties LONDON_GBP =
      new PricerProperties(Path.of("unused"), Map.of("london", "GBP"));
  private static final int FIRST = 1991;
  private static final int PATHS = 500;
  private static final long SEED = 42L;

  private static final DailyTemps TEMPS = BacktestFixtures.defaultTemps();

  static Stream<Arguments> contracts() {
    return Stream.of(
        Arguments.of("Jan call K 400", BacktestFixtures.januaryCall()),
        Arguments.of("Nov-Mar call K 1800", BacktestFixtures.novMarCall()));
  }

  private static PriceRequest request(HddContract c, int target) {
    return new PriceRequest(
        "london",
        c.type(),
        c.firstMonth(),
        c.lastMonth(),
        c.strikeHddDegC(),
        c.tickGbpPerDegC(),
        null,
        null,
        c.baseC(),
        FIRST,
        target - 1,
        target,
        new OuRequest(PATHS, SEED + target));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("contracts")
  void ac1_priceServiceSameWindowAndSeed_matchesBacktestForecasts(String label, HddContract c) {
    BacktestResult backtest =
        WalkForwardBacktest.run(c, TEMPS, FIRST, 2001, 2003, new OuSettings(PATHS, SEED));
    TemperatureSource source = city -> TEMPS;

    for (TargetOutcome t : backtest.targets()) {
      int y = t.seasonYear();
      PriceResponse r = ApiTestSupport.price(source, LONDON_GBP, request(c, y));
      String at = " for target " + y;

      // The burn DTOs carry no sd; the backtest's burn sd is the normal fit's (same seasons).
      Forecast burn = t.forecast(Method.BURN).orElseThrow();
      assertEquals(r.burn().expectedPayoffGbp(), burn.expectedPayoffGbp(), "BURN payoff" + at);
      assertEquals(r.burn().meanIndexHddDegC(), burn.meanIndexHddDegC(), "BURN mean" + at);
      assertEquals(r.normal().sdIndexHddDegC(), burn.sdIndexHddDegC(), "BURN sd" + at);

      Forecast normal = t.forecast(Method.NORMAL).orElseThrow();
      assertEquals(
          r.normal().expectedPayoffGbp(), normal.expectedPayoffGbp(), "NORMAL payoff" + at);
      assertEquals(r.normal().meanIndexHddDegC(), normal.meanIndexHddDegC(), "NORMAL mean" + at);
      assertEquals(r.normal().sdIndexHddDegC(), normal.sdIndexHddDegC(), "NORMAL sd" + at);

      DetrendedDto d = r.detrended();
      Forecast dBurn = t.forecast(Method.DETRENDED_BURN).orElseThrow();
      assertEquals(
          d.burn().expectedPayoffGbp(), dBurn.expectedPayoffGbp(), "DETRENDED_BURN payoff" + at);
      assertEquals(
          d.burn().meanIndexHddDegC(), dBurn.meanIndexHddDegC(), "DETRENDED_BURN mean" + at);
      assertEquals(d.normal().sdIndexHddDegC(), dBurn.sdIndexHddDegC(), "DETRENDED_BURN sd" + at);

      Forecast dNormal = t.forecast(Method.DETRENDED_NORMAL).orElseThrow();
      assertEquals(
          d.normal().expectedPayoffGbp(),
          dNormal.expectedPayoffGbp(),
          "DETRENDED_NORMAL payoff" + at);
      assertEquals(
          d.normal().meanIndexHddDegC(), dNormal.meanIndexHddDegC(), "DETRENDED_NORMAL mean" + at);
      assertEquals(
          d.normal().sdIndexHddDegC(), dNormal.sdIndexHddDegC(), "DETRENDED_NORMAL sd" + at);

      OuDto ou = r.ou();
      Forecast o = t.forecast(Method.OU).orElseThrow();
      assertEquals(SEED + y, ou.seed(), "OU seed" + at);
      assertEquals(ou.expectedPayoffGbp(), o.expectedPayoffGbp(), "OU payoff" + at);
      assertEquals(ou.meanIndexHddDegC(), o.meanIndexHddDegC(), "OU mean" + at);
      assertEquals(ou.sdIndexHddDegC(), o.sdIndexHddDegC(), "OU sd" + at);
      assertEquals(ou.indexQ05HddDegC(), o.indexQ05HddDegC(), "OU q05" + at);
      assertEquals(ou.indexQ95HddDegC(), o.indexQ95HddDegC(), "OU q95" + at);
    }
  }
}
