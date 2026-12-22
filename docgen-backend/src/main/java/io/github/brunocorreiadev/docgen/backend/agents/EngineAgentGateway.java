package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.engine.EngineClient;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextItem;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextKind;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DebuggerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Diagnosis;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumenterStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.MemoryNotesRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.MemoryNotesResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedChangeSet;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedPlan;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedReview;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedStep;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ReviewerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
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
  static final String REVIEWER_OPERATION = "AGENT_REVIEWER";
  static final String DEBUGGER_OPERATION = "AGENT_DEBUGGER";
  static final String DOCUMENTER_OPERATION = "AGENT_DOCUMENTER";
  static final String MEMORY_OPERATION = "AGENT_MEMORY";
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
                        work.totalSteps(),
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

  @Override
  public AgentStep<ReviewDraft> reviewerStep(StepInput input, AgentRun run) {
    ReviewerStepResult result =
        step(run, input, REVIEWER_OPERATION, ReviewerStepResult.class, EngineClient::reviewerStep);
    return answer(result.toolCalls(), result.review() == null ? null : draft(result.review()));
  }

  @Override
  public AgentStep<DiagnosisDraft> debuggerStep(StepInput input, AgentRun run) {
    DebuggerStepResult result =
        step(run, input, DEBUGGER_OPERATION, DebuggerStepResult.class, EngineClient::debuggerStep);
    return answer(
        result.toolCalls(), result.diagnosis() == null ? null : draft(result.diagnosis()));
  }

  @Override
  public AgentStep<ChangeDraft> documenterStep(StepInput input, AgentRun run) {
    DocumenterStepResult result =
        step(
            run,
            input,
            DOCUMENTER_OPERATION,
            DocumenterStepResult.class,
            EngineClient::documenterStep);
    return answer(
        result.toolCalls(), result.changeSet() == null ? null : draft(result.changeSet()));
  }

  @Override
  public List<NoteDraft> memoryNotes(StepInput input, AgentRun run) {
    MemoryNotesResult result =
        call(
            run,
            input.project().id(),
            input.model(),
            MEMORY_OPERATION,
            MemoryNotesResult.class,
            (client, operationId, events) ->
                client.memoryNotes(
                    new MemoryNotesRequest(
                        operationId,
                        input.model(),
                        input.project().name(),
                        input.request(),
                        items(input.context()),
                        input.contextWindow(),
                        null),
                    events));
    return result.notes() == null
        ? List.of()
        : result.notes().stream()
            .filter(note -> note.category() != null)
            .map(note ->
                new NoteDraft(
                    MemoryCategory.valueOf(note.category().name()), note.title(), note.body()))
            .toList();
  }

  private interface AgentCall {
    ResultEvent send(EngineClient client, AgentStepRequest request, Consumer<StreamEvent> events);
  }

  /** The agents that work on what was changed are all given the same. */
  private <T> T step(AgentRun run, StepInput input, String type, Class<T> result, AgentCall call) {
    return call(
        run,
        input.project().id(),
        input.model(),
        type,
        result,
        (client, operationId, events) ->
            call.send(
                client,
                new AgentStepRequest(
                    operationId,
                    input.model(),
                    input.project().name(),
                    input.request(),
                    input.feedback(),
                    tools(input.tools()),
                    items(input.context()),
                    input.stepsLeft(),
                    input.contextWindow(),
                    null),
                events));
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

  /** The same names on both sides, which {@code EngineContractTest} keeps that way. */
  private static ReviewDraft draft(ProposedReview review) {
    List<EngineContract.CodeFinding> findings =
        review.findings() == null ? List.of() : review.findings();
    if (findings.stream().anyMatch(found -> found.category() == null || found.severity() == null)) {
      throw new AgentFailure(
          AgentFailure.OUTPUT_INVALID, "the engine returned a finding without its category");
    }
    return new ReviewDraft(
        review.summary() == null ? "" : review.summary(),
        findings.stream()
            .map(found ->
                new Finding(
                    FindingSource.MODEL,
                    FindingCategory.valueOf(found.category().name()),
                    FindingSeverity.valueOf(found.severity().name()),
                    found.path(),
                    found.message(),
                    found.suggestion()))
            .toList());
  }

  private static DiagnosisDraft draft(Diagnosis diagnosis) {
    ProposedStep step = diagnosis.correction();
    return new DiagnosisDraft(
        diagnosis.cause(),
        step == null ? null : new PlanDraft.Step(step.title(), step.description(), step.files()));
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
