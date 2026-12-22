package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.PreparedChanges;
import io.github.brunocorreiadev.docgen.backend.executions.ProposalRefusedException;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Turns a step of an execution into a change set. It writes nothing. What it returns is shown to
 * the user as a diff, and only an approval leads to a write (D-36, D-48).
 */
@Component
class ExecutorAgent {

  private final AgentModelGateway model;
  private final AgentLoop loop;
  private final ChangePreparer preparer;
  private final ProjectContext settings;

  ExecutorAgent(
      AgentModelGateway model, AgentLoop loop, ChangePreparer preparer, ProjectContext settings) {
    this.model = model;
    this.loop = loop;
    this.preparer = preparer;
    this.settings = settings;
  }

  /**
   * @throws AgentPause when a tool needs the user's approval first
   * @throws AgentFailure when the model did not get there
   */
  PreparedChanges propose(
      AgentDefinition executor,
      StepWork work,
      String modelName,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run) {
    return loop.<ChangeDraft, PreparedChanges>run(
        executor,
        "change set",
        context,
        tools,
        run,
        (offered, items, left) ->
            model.executorStep(
                new AgentModelGateway.ExecutorInput(
                    work, modelName, settings.contextWindow(), offered, items, left),
                run),
        proposed -> prepared(preparer, work.project(), work.step().files(), proposed));
  }

  /** The proposal as the user would see it, or the reason why they never will. */
  static PreparedChanges prepared(
      ChangePreparer preparer, ProjectInfo project, List<String> approved, ChangeDraft proposed) {
    ChangeDraft draft = new ChangeDraft(DocGenMark.unforged(proposed.summary()), proposed.files());
    try {
      return preparer.prepare(project, approved, draft);
    } catch (ProposalRefusedException e) {
      throw new AgentLoop.Refused(e.getMessage());
    }
  }
}
