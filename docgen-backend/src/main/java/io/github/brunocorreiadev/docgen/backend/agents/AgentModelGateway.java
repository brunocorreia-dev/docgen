package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import java.util.UUID;

/**
 * How the agents reach a model. They depend on this port and know neither the engine nor its
 * provider (target architecture §6.1); tests put a script behind it.
 */
interface AgentModelGateway {

  /**
   * One step of the Planner. Blocks until the model answered.
   *
   * @param run stops the call when the task is cancelled
   * @throws AgentFailure when there is no answer, with the code to fail the task with
   */
  AgentStep<PlanDraft> plannerStep(PlannerInput input, AgentRun run);

  /** One step of the Executor; the same rules as {@link #plannerStep}. */
  AgentStep<ChangeDraft> executorStep(ExecutorInput input, AgentRun run);

  /** One step of the Reviewer; the same rules as {@link #plannerStep}. */
  AgentStep<ReviewDraft> reviewerStep(StepInput input, AgentRun run);

  /** One step of the Debugger; the same rules as {@link #plannerStep}. */
  AgentStep<DiagnosisDraft> debuggerStep(StepInput input, AgentRun run);

  /** One step of the Documenter; the same rules as {@link #plannerStep}. */
  AgentStep<ChangeDraft> documenterStep(StepInput input, AgentRun run);

  /** The notes the Memory Agent proposes: one call, without tools. */
  List<NoteDraft> memoryNotes(StepInput input, AgentRun run);

  /**
   * Everything one step of an agent that works on what was changed is given.
   *
   * @param request what the user asked for when they created the task
   * @param feedback the user's words on what they rejected, or null; only for the Documenter
   * @param context what was gathered, untrusted, already within the model's window
   * @param stepsLeft this one included; with 1 the model may only answer with the outcome
   */
  record StepInput(
      ProjectInfo project,
      String request,
      String feedback,
      String model,
      int contextWindow,
      List<AgentTool> tools,
      List<ContextItem> context,
      int stepsLeft) {}

  /**
   * Everything one step of the Executor is given.
   *
   * @param context what was gathered, untrusted, already within the model's window
   * @param stepsLeft this one included; with 1 the model may only answer with the changes
   */
  record ExecutorInput(
      StepWork work,
      String model,
      int contextWindow,
      List<AgentTool> tools,
      List<ContextItem> context,
      int stepsLeft) {}

  /**
   * Everything one step of the Planner is given. The engine keeps nothing between steps.
   *
   * @param request what the user asked for
   * @param feedback the user's comment on the plan they rejected, or null
   * @param context what was gathered, untrusted, already within the model's window
   * @param stepsLeft this one included; with 1 the model may only answer with the plan
   */
  record PlannerInput(
      UUID projectId,
      String projectName,
      String model,
      int contextWindow,
      String request,
      String feedback,
      List<AgentTool> tools,
      List<ContextItem> context,
      int stepsLeft) {}
}
