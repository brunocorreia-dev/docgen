package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.BiFunction;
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
      CountDownLatch stopped = new CountDownLatch(1);
      run.waitingFor(stopped::countDown);
      reached.countDown();
      try {
        stopped.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      throw new AgentRun.Stopped();
    });
    return this;
  }

  private ScriptedModelGateway then(AgentStep<PlanDraft> step) {
    script.add((input, run) -> step);
    return this;
  }
}
