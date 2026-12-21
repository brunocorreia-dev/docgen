package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import java.util.List;

/** The {@code Plan} schema. */
public record PlanView(
    String taskId,
    int version,
    String summary,
    List<StepView> steps,
    List<String> risks,
    List<String> acceptanceCriteria,
    String createdAt) {

  /** The {@code PlanStep} schema; {@code files} are repository-relative, with {@code /}. */
  public record StepView(int index, String title, String description, List<String> files) {}

  public static PlanView of(PlanInfo plan) {
    return new PlanView(
        plan.taskId().toString(),
        plan.version(),
        plan.summary(),
        plan.steps().stream()
            .map(s -> new StepView(s.index(), s.title(), s.description(), s.files()))
            .toList(),
        plan.risks(),
        plan.acceptanceCriteria(),
        plan.createdAt().toString());
  }
}
