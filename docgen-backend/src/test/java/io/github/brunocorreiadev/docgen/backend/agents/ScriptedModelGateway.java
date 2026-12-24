package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * A model that answers from a script and remembers what it was shown: for what a real one cannot be
 * made to do on demand, such as asking for a forbidden tool.
 */
@Component
@Primary
@ConditionalOnProperty("docgen.test.scripted-model")
public class ScriptedModelGateway implements AgentModelGateway {

  public static final String ON = "--docgen.test.scripted-model=true";

  private final BlockingQueue<BiFunction<PlannerInput, AgentRun, AgentStep<PlanDraft>>> script =
      new LinkedBlockingQueue<>();
  private final List<PlannerInput> seen = new ArrayList<>();
  private final BlockingQueue<Supplier<AgentStep<ChangeDraft>>> executorScript =
      new LinkedBlockingQueue<>();
  private final List<ExecutorInput> executorSeen = new ArrayList<>();

  @Override
  public AgentStep<PlanDraft> plannerStep(PlannerInput input, AgentRun run) {
    synchronized (seen) {
      seen.add(input);
    }
    var next = script.poll();
    if (next == null) {
      throw new IllegalStateException("the script is over");
    }
    return next.apply(input, run);
  }

  @Override
  public AgentStep<ChangeDraft> executorStep(ExecutorInput input, AgentRun run) {
    synchronized (executorSeen) {
      executorSeen.add(input);
    }
    var next = executorScript.poll();
    if (next == null) {
      throw new IllegalStateException("the executor's script is over");
    }
    return next.get();
  }

  /** Without a script, the agents that only help find nothing to say. */
  private final BlockingQueue<Supplier<AgentStep<ReviewDraft>>> reviews =
      new LinkedBlockingQueue<>();

  private final BlockingQueue<Supplier<AgentStep<DiagnosisDraft>>> diagnoses =
      new LinkedBlockingQueue<>();
  private final BlockingQueue<Supplier<AgentStep<ChangeDraft>>> documentation =
      new LinkedBlockingQueue<>();
  private final BlockingQueue<Function<AgentRun, List<NoteDraft>>> notes =
      new LinkedBlockingQueue<>();
  private final Map<String, List<StepInput>> helpersSeen = new ConcurrentHashMap<>();

  @Override
  public AgentStep<ReviewDraft> reviewerStep(StepInput input, AgentRun run) {
    return helper("reviewer", input, reviews, new ReviewDraft("Nothing to say", List.of()));
  }

  @Override
  public AgentStep<DiagnosisDraft> debuggerStep(StepInput input, AgentRun run) {
    return helper("debugger", input, diagnoses, new DiagnosisDraft("No idea", null));
  }

  @Override
  public AgentStep<ChangeDraft> documenterStep(StepInput input, AgentRun run) {
    return helper("documenter", input, documentation, new ChangeDraft("Still true", List.of()));
  }

  @Override
  public List<NoteDraft> memoryNotes(StepInput input, AgentRun run) {
    helpersSeen.computeIfAbsent("memory", a -> new CopyOnWriteArrayList<>()).add(input);
    Function<AgentRun, List<NoteDraft>> scripted = notes.poll();
    return scripted == null ? List.of() : scripted.apply(run);
  }

  ScriptedModelGateway memoryProposes(NoteDraft... proposed) {
    return memoryProposesAfter(() -> {}, proposed);
  }

  /** Proposes after {@code meanwhile}: what happens while the model is answering. */
  ScriptedModelGateway memoryProposesAfter(Runnable meanwhile, NoteDraft... proposed) {
    notes.add(run -> {
      meanwhile.run();
      return List.of(proposed);
    });
    return this;
  }

  ScriptedModelGateway memoryFails(RuntimeException failure) {
    return memoryProposesAfter(() -> {
      throw failure;
    });
  }

  /** The Memory Agent waits for its model until it is stopped; opens {@code reached} first. */
  ScriptedModelGateway memoryHangs(CountDownLatch reached) {
    notes.add(run -> {
      throw stoppedAfterWaiting(run, reached);
    });
    return this;
  }

  private <T> AgentStep<T> helper(
      String agent, StepInput input, BlockingQueue<Supplier<AgentStep<T>>> next, T otherwise) {
    helpersSeen.computeIfAbsent(agent, a -> new CopyOnWriteArrayList<>()).add(input);
    Supplier<AgentStep<T>> scripted = next.poll();
    return scripted == null ? new AgentStep<>(List.of(), otherwise) : scripted.get();
  }

  /** What an agent that works on the changes was shown, one entry for each call. */
  List<StepInput> seenBy(String agent) {
    return List.copyOf(helpersSeen.getOrDefault(agent, List.of()));
  }

  ScriptedModelGateway reviewerFinds(String summary, Finding... findings) {
    reviews.add(() -> new AgentStep<>(List.of(), new ReviewDraft(summary, List.of(findings))));
    return this;
  }

  /** Finds nothing, after {@code meanwhile}: what the user does while the model is reading. */
  ScriptedModelGateway reviewerApprovesAfter(Runnable meanwhile) {
    reviews.add(() -> {
      meanwhile.run();
      return new AgentStep<>(List.of(), new ReviewDraft("Fine", List.of()));
    });
    return this;
  }

  ScriptedModelGateway reviewerFails(RuntimeException failure) {
    reviews.add(() -> {
      throw failure;
    });
    return this;
  }

  ScriptedModelGateway debuggerFinds(String cause, PlanDraft.Step correction) {
    diagnoses.add(() -> new AgentStep<>(List.of(), new DiagnosisDraft(cause, correction)));
    return this;
  }

  ScriptedModelGateway debuggerFails(RuntimeException failure) {
    diagnoses.add(() -> {
      throw failure;
    });
    return this;
  }

  ScriptedModelGateway documenterProposes(String summary, ChangeDraft.File... files) {
    documentation.add(() -> new AgentStep<>(List.of(), new ChangeDraft(summary, List.of(files))));
    return this;
  }

  ScriptedModelGateway documenterFails(RuntimeException failure) {
    documentation.add(() -> {
      throw failure;
    });
    return this;
  }

  List<ExecutorInput> executorSeen() {
    synchronized (executorSeen) {
      return List.copyOf(executorSeen);
    }
  }

  ScriptedModelGateway executorAsks(String tool, String argument) {
    return executorAsksAfter(() -> {}, tool, argument);
  }

  /** Asks for a tool after {@code meanwhile}: what the user does while the model is working. */
  ScriptedModelGateway executorAsksAfter(Runnable meanwhile, String tool, String argument) {
    executorScript.add(() -> {
      meanwhile.run();
      return new AgentStep<>(List.of(new AgentStep.ToolRequest(tool, argument)), null);
    });
    return this;
  }

  ScriptedModelGateway executorProposes(String summary, ChangeDraft.File... files) {
    executorScript.add(() -> new AgentStep<>(List.of(), new ChangeDraft(summary, List.of(files))));
    return this;
  }

  List<PlannerInput> seen() {
    synchronized (seen) {
      return List.copyOf(seen);
    }
  }

  ScriptedModelGateway thenAsk(String tool, String argument) {
    return then(new AgentStep<>(List.of(new AgentStep.ToolRequest(tool, argument)), null));
  }

  ScriptedModelGateway thenPlan(PlanDraft plan) {
    return then(new AgentStep<>(List.of(), plan));
  }

  ScriptedModelGateway thenFail(RuntimeException failure) {
    script.add((input, run) -> {
      throw failure;
    });
    return this;
  }

  /**
   * Waits until the run is stopped, as a call to a slow model does; opens {@code reached} first.
   */
  ScriptedModelGateway thenHang(CountDownLatch reached) {
    script.add((input, run) -> {
      throw stoppedAfterWaiting(run, reached);
    });
    return this;
  }

  private static AgentRun.Stopped stoppedAfterWaiting(AgentRun run, CountDownLatch reached) {
    CountDownLatch stopped = new CountDownLatch(1);
    run.waitingFor(stopped::countDown);
    reached.countDown();
    try {
      stopped.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return new AgentRun.Stopped();
  }

  private ScriptedModelGateway then(AgentStep<PlanDraft> step) {
    script.add((input, run) -> step);
    return this;
  }
}
