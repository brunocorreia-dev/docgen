package io.github.brunocorreiadev.docgen.backend.executions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A run of an approved plan.
 *
 * @param number order within the task, from 1
 * @param finishedAt null while it runs or waits for the user
 */
public record ExecutionInfo(
    UUID id,
    UUID taskId,
    int number,
    int planVersion,
    ExecutionState state,
    List<StepInfo> steps,
    Instant startedAt,
    Instant finishedAt) {

  public ExecutionInfo {
    steps = List.copyOf(steps);
  }
}
