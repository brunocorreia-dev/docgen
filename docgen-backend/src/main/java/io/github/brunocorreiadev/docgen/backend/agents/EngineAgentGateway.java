package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextItem;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextKind;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedPlan;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import org.springframework.stereotype.Component;

/**
 * The model gateway over the engine. Each step is an AI operation like any other: it waits its turn
 * in the inference lane (D-24), is recorded with its metrics and can be cancelled.
 */
@Component
class EngineAgentGateway implements AgentModelGateway {

  static final String PLANNER_OPERATION = "AGENT_PLANNER";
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
            operationId ->
                new PlannerStepRequest(
                    operationId,
                    input.model(),
                    input.projectName(),
                    input.request(),
                    input.feedback(),
                    input.tools().stream()
                        .map(tool -> new EngineContract.AgentTool(tool.name(), tool.description()))
                        .toList(),
                    input.context().stream().map(EngineAgentGateway::item).toList(),
                    input.stepsLeft(),
                    input.contextWindow(),
                    null));
    List<EngineContract.ToolCall> calls =
        result.toolCalls() == null ? List.of() : result.toolCalls();
    if (calls.isEmpty() == (result.plan() == null)) {
      // The engine validates this; a broken or replaced engine must not get past it.
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the engine returned neither tool calls nor a plan");
    }
    return new AgentStep<>(
        calls.stream()
            .map(call ->
                new AgentStep.ToolRequest(
                    call.tool() == null ? "" : call.tool(),
                    call.argument() == null ? "" : call.argument()))
            .toList(),
        result.plan() == null ? null : draft(result.plan()));
  }

  private interface RequestFactory {
    PlannerStepRequest create(UUID operationId);
  }

  private PlannerStepResult call(
      AgentRun run, UUID projectId, String model, RequestFactory request) {
    requireEngine(run);
    AiTicket<PlannerStepResult> ticket =
        ai.submit(
            Lane.INFERENCE,
            projectId,
            PLANNER_OPERATION,
            model,
            EngineContract.JSON.writeValueAsString(Map.of("task_id", run.taskId())),
            (client, operationId, events) ->
                EngineContract.payload(
                    client.plannerStep(request.create(operationId), events),
                    PlannerStepResult.class),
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

  private static AgentContextItem item(ContextItem item) {
    return new AgentContextItem(
        AgentContextKind.valueOf(item.kind().name()), item.title(), item.content());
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
