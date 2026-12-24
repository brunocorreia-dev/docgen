package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The loop of an agent with tools: ask the model for a step, run the tools it asked for, repeat
 * until it answers with an outcome DocGen accepts. The loop, its limit and what counts as an
 * outcome are decided here; the model only proposes (D-37).
 */
@Component
class AgentLoop {

  /** Most tool calls taken from one answer; the engine contract has the same limit. */
  private static final int MAX_CALLS = 3;

  /** One call to the model. */
  interface Ask<T> {
    /**
     * @param stepsLeft this one included; with 1 the model may only answer with the outcome
     */
    AgentStep<T> step(List<AgentTool> tools, List<ContextItem> context, int stepsLeft);
  }

  /** Checks an outcome as untrusted input, and turns it into what the caller needs. */
  interface Check<T, R> {
    /**
     * @throws Refused with a reason for the model, which may then try again
     */
    R accept(T outcome);
  }

  /** The outcome is not one DocGen can use. */
  static final class Refused extends RuntimeException {
    Refused(String reason) {
      super(reason, null, false, false);
    }
  }

  /**
   * @param outcome what the agent works towards, in a few words: "plan"
   * @throws AgentPause when a tool needs the user's approval first
   * @throws AgentFailure when the model did not get there
   */
  <T, R> R run(
      AgentDefinition agent,
      String outcome,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run,
      Ask<T> model,
      Check<T, R> check) {
    String refused = null;
    for (int left = agent.maxSteps(); left > 0; left--) {
      run.check();
      AgentStep<T> step = model.step(tools.offered(), context.items(), left);
      run.check();
      if (step.outcome() == null) {
        refused = null;
        for (AgentStep.ToolRequest call : step.toolRequests().stream().limit(MAX_CALLS).toList()) {
          run.check();
          context.add(tools.run(call, context.resultTokens()));
        }
        continue;
      }
      try {
        return check.accept(step.outcome());
      } catch (Refused e) {
        // Back to the model as data: the reason may repeat what the model wrote.
        refused = e.getMessage();
        context.add(
            new ContextItem(
                ContextItem.Kind.NOTICE,
                "Your " + outcome + " was refused",
                ToolText.cut(refused, 200)));
      }
    }
    if (refused != null) {
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the model's " + outcome + " was not valid: " + refused);
    }
    throw new AgentFailure(
        AgentFailure.STEP_LIMIT,
        "the model did not reach a " + outcome + " in " + agent.maxSteps() + " steps");
  }
}
