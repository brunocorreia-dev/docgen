package io.github.brunocorreiadev.docgen.backend.tasks;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A version of a task's plan (the contract's {@code Plan}). */
public record PlanInfo(
    UUID taskId,
    int version,
    String summary,
    List<Step> steps,
    List<String> risks,
    List<String> acceptanceCriteria,
    Instant createdAt) {

  public PlanInfo {
    steps = List.copyOf(steps);
    risks = List.copyOf(risks);
    acceptanceCriteria = List.copyOf(acceptanceCriteria);
  }

  /**
   * @param index position in the plan, from 1
   * @param files repository-relative paths the step expects to touch
   */
  public record Step(int index, String title, String description, List<String> files) {

    public Step {
      files = List.copyOf(files);
    }
  }
}
