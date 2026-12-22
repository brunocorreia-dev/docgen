package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.StepInfo;
import java.time.Instant;
import java.util.List;

/** The {@code Execution} schema: one run of an approved plan, with its steps. */
public record ExecutionView(
    String id,
    String taskId,
    int number,
    int planVersion,
    String state,
    List<StepView> steps,
    String startedAt,
    String finishedAt) {

  /** The {@code ExecutionStep} schema; {@code summary} was written by the model. */
  public record StepView(
      int index,
      String origin,
      String title,
      String description,
      List<String> files,
      String state,
      String summary,
      String startedAt,
      String finishedAt) {

    static StepView of(StepInfo step) {
      return new StepView(
          step.index(),
          step.origin().name(),
          step.title(),
          step.description(),
          step.files(),
          step.state().name(),
          step.summary(),
          text(step.startedAt()),
          text(step.finishedAt()));
    }
  }

  public static ExecutionView of(ExecutionInfo execution) {
    return new ExecutionView(
        execution.id().toString(),
        execution.taskId().toString(),
        execution.number(),
        execution.planVersion(),
        execution.state().name(),
        execution.steps().stream().map(StepView::of).toList(),
        text(execution.startedAt()),
        text(execution.finishedAt()));
  }

  static String text(Instant instant) {
    return instant == null ? null : instant.toString();
  }
}
