package com.weatherderivatives.pricer.domain.backtest;

import com.weatherderivatives.pricer.adapter.out.file.ParquetTemperatureLoader;
import com.weatherderivatives.pricer.domain.contract.ContractType;
import com.weatherderivatives.pricer.domain.contract.HddContract;
import com.weatherderivatives.pricer.domain.index.DailyTemps;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Runs the spec 008 backtest on a published city file and prints markdown tables. Not a test: it
 * reads {@code data/}, which is never committed, so {@code ./gradlew test} does not run it. Run it
 * with {@code ./gradlew runLondonBacktest} (args: data dir, default {@code data/pricer}; city,
 * default {@code london}).
 *
 * <p>Contracts: Jan call K 400 (targets 2001..2024) and Nov–Mar call K 1800 (targets 2001..2023;
 * season 2024 would need March 2025), tick £20, daily HDD to 1 dp, training from 1991, OU 20,000
 * paths, seed 42.
 */
public final class LondonBacktestRunner {

  private LondonBacktestRunner() {}

  /**
   * Entry point.
   *
   * @param args optional data dir and city
   */
  public static void main(String[] args) {
    Path dataDir = Path.of(args.length > 0 ? args[0] : "data/pricer");
    String city = args.length > 1 ? args[1] : "london";
    DailyTemps temps = new ParquetTemperatureLoader(dataDir).load(city);
    OuSettings ou = OuSettings.withDefaultPaths(42L);

    YearMonth jan = YearMonth.of(2001, 1);
    report(
        "Jan call K 400",
        HddContract.of(
            ContractType.CALL, jan, jan, 400.0, 20.0, OptionalDouble.empty(), OptionalInt.of(1)),
        temps,
        2024,
        ou);
    report(
        "Nov–Mar call K 1800",
        HddContract.of(
            ContractType.CALL,
            YearMonth.of(2001, 11),
            YearMonth.of(2002, 3),
            1800.0,
            20.0,
            OptionalDouble.empty(),
            OptionalInt.of(1)),
        temps,
        2023,
        ou);
  }

  private static void report(
      String name, HddContract contract, DailyTemps temps, int lastTarget, OuSettings ou) {
    long t0 = System.nanoTime();
    BacktestResult r = WalkForwardBacktest.run(contract, temps, 1991, 2001, lastTarget, ou);
    double seconds = (System.nanoTime() - t0) / 1e9;
    System.out.printf(
        Locale.ROOT,
        "%n### %s: targets 2001..%d (n = %d), %.1f s%n%n",
        name,
        lastTarget,
        r.targets().size(),
        seconds);
    System.out.println(
        "| Method | Payoff bias £ (± SE) | Payoff RMSE £ | Index bias (± SE) | 90% coverage"
            + " | Mean CRPS | CRPS − DETRENDED_NORMAL (± SE) |");
    System.out.println("| --- | --- | --- | --- | --- | --- | --- |");
    for (Map.Entry<Method, MethodSummary> e : r.summaries().entrySet()) {
      MethodSummary s = e.getValue();
      System.out.printf(
          Locale.ROOT,
          "| %s | %+.1f (± %.1f) | %.1f | %+.1f (± %.1f) | %d/%d = %.2f | %.2f | %+.2f (± %.2f)"
              + " |%n",
          e.getKey(),
          s.payoffBiasGbp(),
          s.payoffBiasStdErrorGbp().orElse(Double.NaN),
          s.payoffRmseGbp(),
          s.indexBiasHddDegC(),
          s.indexBiasStdErrorHddDegC().orElse(Double.NaN),
          s.insideCount(),
          s.targetCount(),
          s.coverage90(),
          s.meanCrpsHddDegC(),
          s.pairedCrpsDiffHddDegC(),
          s.pairedCrpsDiffStdErrorHddDegC().orElse(Double.NaN));
    }
    System.out.println();
    System.out.println("| Season | Realised index | Realised £ | " + methodsHeader(r) + " |");
    System.out.println("| --- | --- | --- |" + " --- |".repeat(r.summaries().size()));
    for (TargetOutcome t : r.targets()) {
      StringBuilder row =
          new StringBuilder(
              String.format(
                  Locale.ROOT,
                  "| %d | %.1f | %.0f |",
                  t.seasonYear(),
                  t.realisedIndexHddDegC(),
                  t.realisedPayoffGbp()));
      for (Method m : r.summaries().keySet()) {
        Forecast f = t.forecast(m).orElseThrow();
        row.append(
            String.format(
                Locale.ROOT,
                " %.0f / %.1f%s |",
                f.expectedPayoffGbp(),
                f.meanIndexHddDegC(),
                f.inside90() ? "" : " *"));
      }
      System.out.println(row);
    }
    System.out.println(
        "\nCells: expected payoff £ / mean index; * = realised index outside the 5–95% range.");
  }

  private static String methodsHeader(BacktestResult r) {
    return String.join(
        " | ", r.summaries().keySet().stream().map(Method::name).toArray(String[]::new));
  }
}
