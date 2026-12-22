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
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Turns a request into a plan: asks the model for a step, runs the tools it asked for, and repeats
 * until it answers with a plan DocGen accepts. The loop, its limit and what counts as a plan are
 * decided here; the model only proposes (D-37).
 */
@Component
class PlannerAgent {

  /** Most tool calls taken from one answer; the engine contract has the same limit. */
  private static final int MAX_CALLS = 3;

  private static final Pattern FORGED_MARK =
      Pattern.compile("[\\[]docgen[\\]]", Pattern.CASE_INSENSITIVE);

  private final AgentModelGateway model;
  private final AgentRegistry registry;
  private final ProjectContext settings;

  PlannerAgent(AgentModelGateway model, AgentRegistry registry, ProjectContext settings) {
    this.model = model;
    this.registry = registry;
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
    List<AgentTool> offered = registry.toolsOf(planner);
    String refused = null;
    for (int left = planner.maxSteps(); left > 0; left--) {
      run.check();
      AgentStep<PlanDraft> step =
          model.plannerStep(
              new AgentModelGateway.PlannerInput(
                  project.id(),
                  project.name(),
                  modelName,
                  settings.contextWindow(),
                  task.request(),
                  feedback,
                  offered,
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
      PlanDraft draft = normalized(step.outcome());
      try {
        TaskWorkflow.requireValid(draft);
        return withRisks(draft, PlanRisks.of(draft, tools.inventory()));
      } catch (TaskException e) {
        // Back to the model as data: the reason may repeat a path the plan had.
        refused = e.getMessage();
        context.add(
            new ContextItem(
                ContextItem.Kind.NOTICE, "Your plan was refused", ToolText.cut(refused, 200)));
      }
    }
    if (refused != null) {
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the model's plan was not valid: " + refused);
    }
    throw new AgentFailure(
        AgentFailure.STEP_LIMIT,
        "the model did not reach a plan in " + planner.maxSteps() + " steps");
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
      risks.add(FORGED_MARK.matcher(risk).replaceAll("(DocGen)"));
    }
    return new PlanDraft(draft.summary(), draft.steps(), risks, draft.acceptanceCriteria());
  }
}
