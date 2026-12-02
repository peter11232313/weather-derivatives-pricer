package com.weatherderivatives.pricer.adapter.in.web;

import com.weatherderivatives.pricer.application.port.in.RunBacktestUseCase;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /backtest} (spec 006 amendment E): maps the request to a command, calls the {@link
 * RunBacktestUseCase} (the inbound port) and maps the result to the response.
 */
@RestController
public class BacktestController {

  private final RunBacktestUseCase useCase;

  /**
   * Creates the controller.
   *
   * @param useCase the backtest use case
   */
  public BacktestController(RunBacktestUseCase useCase) {
    this.useCase = useCase;
  }

  /**
   * Runs a walk-forward backtest.
   *
   * @param request the JSON request
   * @return the per-method summaries and the per-target forecasts
   */
  @PostMapping(path = "/backtest", consumes = "application/json", produces = "application/json")
  public BacktestResponse backtest(@RequestBody BacktestRequest request) {
    return BacktestWebMapper.toResponse(useCase.run(BacktestWebMapper.toCommand(request)));
  }
}
