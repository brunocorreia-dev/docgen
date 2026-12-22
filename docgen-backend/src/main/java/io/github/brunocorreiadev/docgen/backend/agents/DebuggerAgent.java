package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Finds why a verification failed. It reads and proposes: it runs no command and changes no file,
 * and its correction becomes a step only if the user accepts it (D-49).
 */
@Component
class DebuggerAgent {

  private final AgentModelGateway model;
  private final AgentLoop loop;
  private final ProjectContext settings;

  DebuggerAgent(AgentModelGateway model, AgentLoop loop, ProjectContext settings) {
    this.model = model;
    this.loop = loop;
    this.settings = settings;
  }

  /**
   * @throws AgentFailure when the model did not get there
   */
  DiagnosisDraft investigate(
      AgentDefinition debugger,
      TaskInfo task,
      ProjectInfo project,
      String modelName,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run) {
    return loop.<DiagnosisDraft, DiagnosisDraft>run(
        debugger,
        "diagnosis",
        context,
        tools,
        run,
        (offered, items, left) ->
            model.debuggerStep(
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
        DebuggerAgent::checked);
  }

  /** The correction becomes a step, so it follows the rules of the steps of a plan. */
  private static DiagnosisDraft checked(DiagnosisDraft draft) {
    if (draft.cause() == null || draft.cause().isBlank()) {
      throw new AgentLoop.Refused("the cause is empty");
    }
    String cause = DocGenMark.unforged(draft.cause());
    PlanDraft.Step step = draft.correction();
    if (step == null) {
      return new DiagnosisDraft(cause, null);
    }
    PlanDraft.Step correction =
        new PlanDraft.Step(
            step.title() == null ? null : DocGenMark.unforged(step.title()),
            step.description() == null ? null : DocGenMark.unforged(step.description()),
            step.files().stream().map(ToolText::path).distinct().toList());
    try {
      TaskWorkflow.requireValid(new PlanDraft(cause, List.of(correction), List.of(), List.of()));
    } catch (TaskException e) {
      throw new AgentLoop.Refused(e.getMessage());
    }
    return new DiagnosisDraft(cause, correction);
  }
}
