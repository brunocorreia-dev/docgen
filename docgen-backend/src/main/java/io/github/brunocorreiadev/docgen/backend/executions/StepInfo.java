package io.github.brunocorreiadev.docgen.backend.executions;

import java.time.Instant;
import java.util.List;

/**
 * A step of an execution.
 *
 * @param index position in the execution, from 1; the steps of the plan come first
 * @param description what to do in an added step; null for a step of the plan, which has it
 * @param files the files an added step means to change; empty for a step of the plan
 * @param summary what the agent said it did, written by the model; null before its answer
 */
public record StepInfo(
    int index,
    StepOrigin origin,
    String title,
    String description,
    List<String> files,
    StepState state,
    String summary,
    Instant startedAt,
    Instant finishedAt) {

  public StepInfo {
    files = List.copyOf(files);
  }
}
