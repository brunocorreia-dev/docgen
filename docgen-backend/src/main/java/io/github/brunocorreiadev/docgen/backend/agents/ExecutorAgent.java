package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.PreparedChanges;
import io.github.brunocorreiadev.docgen.backend.executions.ProposalRefusedException;
import org.springframework.stereotype.Component;

/**
 * Turns a step of an approved plan into a change set: the same loop as the Planner's, with tools
 * until the model answers with changes DocGen accepts. It writes nothing. What it returns is shown
 * to the user as a diff, and only an approval leads to a write (D-36, D-48).
 */
@Component
class ExecutorAgent {

  /** Most tool calls taken from one answer; the engine contract has the same limit. */
  private static final int MAX_CALLS = 3;

  private final AgentModelGateway model;
  private final ChangePreparer preparer;
  private final ProjectContext settings;

  ExecutorAgent(AgentModelGateway model, ChangePreparer preparer, ProjectContext settings) {
    this.model = model;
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
    String refused = null;
    for (int left = executor.maxSteps(); left > 0; left--) {
      run.check();
      AgentStep<ChangeDraft> step =
          model.executorStep(
              new AgentModelGateway.ExecutorInput(
                  work,
                  modelName,
                  settings.contextWindow(),
                  tools.offered(),
                  context.items(),
                  left),
              run);
      run.check();
      if (step.outcome() == null) {
        refused = null;
        for (AgentStep.ToolRequest call : step.toolRequests().stream().limit(MAX_CALLS).toList()) {
          run.check();
          context.add(tools.run(call, context.resultTokens()));
        }
        continue;
      }
      ChangeDraft draft =
          new ChangeDraft(DocGenMark.unforged(step.outcome().summary()), step.outcome().files());
      try {
        return preparer.prepare(work.project(), work.step().files(), draft);
      } catch (ProposalRefusedException e) {
        refused = e.getMessage();
        context.add(
            new ContextItem(
                ContextItem.Kind.NOTICE,
                "Your change set was refused",
                ToolText.cut(refused, 200)));
      }
    }
    if (refused != null) {
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the model's changes were not valid: " + refused);
    }
    throw new AgentFailure(
        AgentFailure.STEP_LIMIT,
        "the model did not propose the changes of the step in " + executor.maxSteps() + " steps");
  }
}
