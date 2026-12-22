package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import org.springframework.stereotype.Component;

/** Looks for problems in what was changed. It reports findings; the verdict is DocGen's (D-49). */
@Component
class ReviewerAgent {

  private final AgentModelGateway model;
  private final AgentLoop loop;
  private final ProjectContext settings;

  ReviewerAgent(AgentModelGateway model, AgentLoop loop, ProjectContext settings) {
    this.model = model;
    this.loop = loop;
    this.settings = settings;
  }

  /**
   * @throws AgentFailure when the model did not get there
   */
  ReviewDraft review(
      AgentDefinition reviewer,
      TaskInfo task,
      ProjectInfo project,
      String modelName,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run) {
    return loop.<ReviewDraft, ReviewDraft>run(
        reviewer,
        "review",
        context,
        tools,
        run,
        (offered, items, left) ->
            model.reviewerStep(
                new AgentModelGateway.StepInput(
                    project,
                    task.request(),
                    null,
                    modelName,
                    settings.contextWindow(),
                    offered,
                    items,
                    left),
                run),
        ReviewerAgent::checked);
  }

  private static ReviewDraft checked(ReviewDraft draft) {
    if (draft.summary().isBlank()) {
      throw new AgentLoop.Refused("the summary is empty");
    }
    if (draft.findings().stream().anyMatch(finding -> finding.message().isBlank())) {
      throw new AgentLoop.Refused("a finding does not say what is wrong");
    }
    return new ReviewDraft(
        DocGenMark.unforged(draft.summary()),
        draft.findings().stream()
            .map(finding ->
                new Finding(
                    finding.source(),
                    finding.category(),
                    finding.severity(),
                    finding.path() == null ? null : ToolText.path(finding.path()),
                    DocGenMark.unforged(finding.message()),
                    finding.suggestion() == null
                        ? null
                        : DocGenMark.unforged(finding.suggestion())))
            .toList());
  }
}
