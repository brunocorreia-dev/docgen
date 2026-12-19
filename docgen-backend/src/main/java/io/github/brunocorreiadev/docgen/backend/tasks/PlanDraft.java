package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;
import java.util.Objects;

/**
 * A plan proposed for a task, before it is stored as a new version. In B7 it comes from the
 * Planner, that is from a model: every field is checked by {@link TaskWorkflow#submitPlan} as
 * untrusted input.
 */
public record PlanDraft(
    String summary, List<Step> steps, List<String> risks, List<String> acceptanceCriteria) {

  public PlanDraft {
    steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
    risks = risks == null ? List.of() : List.copyOf(risks);
    acceptanceCriteria = acceptanceCriteria == null ? List.of() : List.copyOf(acceptanceCriteria);
  }

  /**
   * @param files repository-relative paths the step expects to touch
   */
  public record Step(String title, String description, List<String> files) {

    public Step {
      files = files == null ? List.of() : List.copyOf(files);
    }
  }
}
