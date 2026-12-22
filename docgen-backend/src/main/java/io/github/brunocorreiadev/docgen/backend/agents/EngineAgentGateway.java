package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.engine.EngineClient;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextItem;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextKind;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedChangeSet;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedPlan;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedStep;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/**
 * The model gateway over the engine. Each step is an AI operation like any other: it waits its turn
 * in the inference lane (D-24), is recorded with its metrics and can be cancelled.
 */
@Component
class EngineAgentGateway implements AgentModelGateway {

  static final String PLANNER_OPERATION = "AGENT_PLANNER";
  static final String EXECUTOR_OPERATION = "AGENT_EXECUTOR";
  static final String ENGINE_UNAVAILABLE = "ENGINE_UNAVAILABLE";

  private final AiOperations ai;
  private final EngineProcessManager engine;

  EngineAgentGateway(AiOperations ai, EngineProcessManager engine) {
    this.ai = ai;
    this.engine = engine;
  }

  @Override
  public AgentStep<PlanDraft> plannerStep(PlannerInput input, AgentRun run) {
    PlannerStepResult result =
        call(
            run,
            input.projectId(),
            input.model(),
            PLANNER_OPERATION,
            PlannerStepResult.class,
            (client, operationId, events) ->
                client.plannerStep(
                    new PlannerStepRequest(
                        operationId,
                        input.model(),
                        input.projectName(),
                        input.request(),
                        input.feedback(),
                        tools(input.tools()),
                        items(input.context()),
                        input.stepsLeft(),
                        input.contextWindow(),
                        null),
                    events));
    return answer(result.toolCalls(), result.plan() == null ? null : draft(result.plan()));
  }

  @Override
  public AgentStep<ChangeDraft> executorStep(ExecutorInput input, AgentRun run) {
    StepWork work = input.work();
    ExecutorStepResult result =
        call(
            run,
            work.project().id(),
            input.model(),
            EXECUTOR_OPERATION,
            ExecutorStepResult.class,
            (client, operationId, events) ->
                client.executorStep(
                    new ExecutorStepRequest(
                        operationId,
                        input.model(),
                        work.project().name(),
                        work.task().request(),
                        new ProposedStep(
                            work.step().title(), work.step().description(), work.step().files()),
                        work.step().index(),
                        work.plan().steps().size(),
                        work.feedback(),
                        tools(input.tools()),
                        items(input.context()),
                        input.stepsLeft(),
                        input.contextWindow(),
                        null),
                    events));
    return answer(
        result.toolCalls(), result.changeSet() == null ? null : draft(result.changeSet()));
  }

  /** The engine validates that there is one of the two; a broken one must not get past this. */
  private static <T> AgentStep<T> answer(List<EngineContract.ToolCall> toolCalls, T outcome) {
    List<EngineContract.ToolCall> calls = toolCalls == null ? List.of() : toolCalls;
    if (calls.isEmpty() == (outcome == null)) {
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the engine returned neither tool calls nor an outcome");
    }
    return new AgentStep<>(
        calls.stream()
            .map(call ->
                new AgentStep.ToolRequest(
                    call.tool() == null ? "" : call.tool(),
                    call.argument() == null ? "" : call.argument()))
            .toList(),
        outcome);
  }

  private interface StepCall {
    ResultEvent send(EngineClient client, UUID operationId, Consumer<StreamEvent> events);
  }

  private <T> T call(
      AgentRun run, UUID projectId, String model, String type, Class<T> result, StepCall step) {
    requireEngine(run);
    AiTicket<T> ticket =
        ai.submit(
            Lane.INFERENCE,
            projectId,
            type,
            model,
            EngineContract.JSON.writeValueAsString(Map.of("task_id", run.taskId())),
            (client, operationId, events) ->
                EngineContract.payload(step.send(client, operationId, events), result),
            null);
    run.waitingFor(() -> ai.cancel(ticket.operationId()));
    try {
      return ticket.result().join();
    } catch (CompletionException e) {
      throw failure(run, e);
    } finally {
      run.waitingFor(null);
    }
  }

  /** In the CLI and the server the engine starts on demand: here, before the first step. */
  private void requireEngine(AgentRun run) {
    if (engine.status().state() == EngineStatus.State.AVAILABLE) {
      return;
    }
    EngineStatus status = engine.start();
    // Ctrl+C in the CLI stops the engine too, to end a start that hangs: that is no engine failure.
    run.check();
    if (status.state() != EngineStatus.State.AVAILABLE) {
      throw new AgentFailure(
          ENGINE_UNAVAILABLE,
          "the engine is not available" + (status.detail() == null ? "" : ": " + status.detail()));
    }
  }

  private static RuntimeException failure(AgentRun run, CompletionException e) {
    if (run.stopped()) {
      return new AgentRun.Stopped();
    }
    return switch (e.getCause()) {
      case EngineUnavailableException unavailable ->
          new AgentFailure(ENGINE_UNAVAILABLE, unavailable.getMessage(), unavailable);
      // Cancelled by someone else than this run: DocGen is closing.
      case EngineException cancelled when cancelled.code() == ErrorCode.CANCELLED ->
          new AgentRun.Stopped();
      case EngineException refused ->
          new AgentFailure(refused.code().name(), refused.getMessage(), refused);
      case RuntimeException other -> other;
      case null, default -> e;
    };
  }

  private static List<EngineContract.AgentTool> tools(List<AgentTool> tools) {
    return tools.stream()
        .map(tool -> new EngineContract.AgentTool(tool.name(), tool.description()))
        .toList();
  }

  private static List<AgentContextItem> items(List<ContextItem> items) {
    return items.stream()
        .map(item ->
            new AgentContextItem(
                AgentContextKind.valueOf(item.kind().name()), item.title(), item.content()))
        .toList();
  }

  /** A model may leave fields out; what is missing is refused later, with a reason for it. */
  private static ChangeDraft draft(ProposedChangeSet set) {
    return new ChangeDraft(
        set.summary() == null ? "" : set.summary(),
        set.changes() == null
            ? List.of()
            : set.changes().stream()
                .map(change ->
                    new ChangeDraft.File(
                        ChangeAction.valueOf(change.action().name()),
                        change.path(),
                        change.content(),
                        change.edits() == null
                            ? List.of()
                            : change.edits().stream()
                                .map(edit -> new ChangeDraft.Edit(edit.find(), edit.replace()))
                                .toList()))
                .toList());
  }

  private static PlanDraft draft(ProposedPlan plan) {
    return new PlanDraft(
        plan.summary(),
        plan.steps() == null
            ? List.of()
            : plan.steps().stream()
                .map(step -> new PlanDraft.Step(step.title(), step.description(), step.files()))
                .toList(),
        plan.risks(),
        plan.acceptanceCriteria());
  }
}
