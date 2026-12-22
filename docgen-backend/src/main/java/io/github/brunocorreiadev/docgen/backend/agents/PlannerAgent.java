package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Turns a request into a plan, which the user approves or sends back. It only reads. */
@Component
class PlannerAgent {

  private final AgentModelGateway model;
  private final AgentLoop loop;
  private final ProjectContext settings;

  PlannerAgent(AgentModelGateway model, AgentLoop loop, ProjectContext settings) {
    this.model = model;
    this.loop = loop;
    this.settings = settings;
  }

  /**
   * @param feedback the user's comment on the plan they rejected, or null
   * @return a plan {@link TaskWorkflow#submitPlan} accepts, with DocGen's own risks first
   * @throws AgentFailure when the model did not get there
   */
  PlanDraft plan(
      AgentDefinition planner,
      TaskInfo task,
      ProjectInfo project,
      String modelName,
      String feedback,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run) {
    return loop.<PlanDraft, PlanDraft>run(
        planner,
        "plan",
        context,
        tools,
        run,
        (offered, items, left) ->
            model.plannerStep(
                new AgentModelGateway.PlannerInput(
                    project.id(),
                    project.name(),
                    modelName,
                    settings.contextWindow(),
                    task.request(),
                    feedback,
                    offered,
                    items,
                    left),
                run),
        proposed -> {
          PlanDraft draft = normalized(proposed);
          try {
            TaskWorkflow.requireValid(draft);
          } catch (TaskException e) {
            throw new AgentLoop.Refused(e.getMessage());
          }
          return withRisks(draft, PlanRisks.of(draft, tools.inventory()));
        });
  }

  /** Models often write {@code ./src/App.java}: the same file, spelled as DocGen spells it. */
  private static PlanDraft normalized(PlanDraft draft) {
    return new PlanDraft(
        draft.summary(),
        draft.steps().stream()
            .map(step ->
                new PlanDraft.Step(
                    step.title(),
                    step.description(),
                    step.files().stream().map(PlannerAgent::withoutDot).distinct().toList()))
            .toList(),
        draft.risks(),
        draft.acceptanceCriteria());
  }

  private static String withoutDot(String path) {
    String plain = path;
    while (plain.startsWith("./")) {
      plain = plain.substring(2);
    }
    return plain;
  }

  private static PlanDraft withRisks(PlanDraft draft, List<String> own) {
    List<String> risks = new ArrayList<>();
    own.forEach(risk -> risks.add(TaskText.truncate(risk, TaskWorkflow.MAX_TEXT_LENGTH)));
    for (String risk : draft.risks()) {
      if (risks.size() == TaskWorkflow.MAX_LIST_ITEMS) {
        break;
      }
      // Only DocGen's own risks carry its mark, wherever in the text the model wrote it.
      risks.add(DocGenMark.unforged(risk));
    }
    return new PlanDraft(draft.summary(), draft.steps(), risks, draft.acceptanceCriteria());
  }
}
