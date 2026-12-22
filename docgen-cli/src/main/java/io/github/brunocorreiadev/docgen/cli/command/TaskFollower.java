package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.AgentActivityView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityLog;
import io.github.brunocorreiadev.docgen.backend.agents.Orchestrator;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Stays with a task while the agents work on it: shows what they do on standard error and returns
 * when the task needs the user again (D-47).
 *
 * <p>Without a server the agents run in this very process, so the command cannot end before they
 * do, and Ctrl+C interrupts the task, which can be resumed. With a server the agents run there, and
 * Ctrl+C only stops watching. Both sides are polled the same way, through the gateway: an event
 * stream would save a request or two a second, on the loopback, at the price of a second path.
 */
final class TaskFollower {

  /** Where the agents work today. An approved plan waits for the user until it can be executed. */
  private static final Set<TaskState> WORKING =
      EnumSet.of(TaskState.CREATED, TaskState.ANALYZING, TaskState.PLANNING);

  private static final Duration LOCAL_PAUSE = Duration.ofMillis(250);
  private static final Duration SERVER_PAUSE = Duration.ofMillis(500);

  /** A local model can think for minutes: after this long in silence, say that it still does. */
  private static final Duration SILENCE = Duration.ofSeconds(30);

  private final CliContext context;
  private final Gateway gateway;
  private final UUID taskId;
  private final String id;

  /** The last activity line shown, or skipped because it is older than this command. */
  private int seen;

  /** Whether the agents were seen working, or about to. */
  private boolean worked;

  private long started;
  private long lastWords;

  private TaskFollower(CliContext context, TaskView task) {
    this.context = context;
    this.gateway = context.gateway();
    this.taskId = UUID.fromString(task.id());
    this.id = Formats.shortId(task.id());
  }

  /** For a task that was just created: everything its agents do is shown. */
  static TaskFollower ofNew(CliContext context, TaskView task) {
    return new TaskFollower(context, task);
  }

  /**
   * For a task with a past. Call it before the decision that puts the agents to work, so that what
   * they did before is skipped and nothing they do after it is.
   */
  static TaskFollower fromNow(CliContext context, TaskView task) {
    TaskFollower follower = new TaskFollower(context, task);
    follower.read(line -> {});
    return follower;
  }

  /**
   * Follows the task until the agents stop, then reports where it stands: the plan to decide on, or
   * why there is none. JSON output has the task, also when it failed: the failure is part of it.
   *
   * @return the exit code of a task that stopped where it should
   * @throws CliException when it failed or was cancelled
   */
  int run() {
    TaskView task = follow();
    Output output = context.output();
    if (output.json()) {
      output.json(task);
    }
    switch (TaskState.valueOf(task.state())) {
      case FAILED -> throw failed(task);
      case CANCELLED ->
          throw new CliException(
              ExitCodes.CONFLICT,
              "INVALID_STATE",
              "Task " + id + " was cancelled while the agents worked on it.",
              null);
      default -> {
        // A task that no agent works on yet has nothing more to say than the command already did.
        if (!output.json() && worked) {
          output.line();
          if (TaskFormats.awaitsPlan(task)) {
            PlanCommand.showPending(output, task, gateway.plan(taskId));
          } else {
            output.line("Task " + id + " is " + TaskFormats.state(task) + ".");
          }
        }
      }
    }
    return ExitCodes.OK;
  }

  private TaskView follow() {
    boolean here = gateway.server().isEmpty();
    Runnable stop = here ? stopHere() : () -> {};
    explainInterrupt(here);
    started = System.nanoTime();
    lastWords = started;
    try (CliContext.Registration registration = context.onInterrupt(stop)) {
      while (true) {
        // The state first: what the agents did before it changed is then already in the log.
        TaskView task = gateway.task(taskId);
        read(this::show);
        if (!WORKING.contains(TaskState.valueOf(task.state()))) {
          if (task.failure() != null && task.failure().code().equals(TaskWorkflow.INTERRUPTED)) {
            context.checkInterrupted();
          }
          return task;
        }
        worked = true;
        if (!here) {
          context.checkInterrupted();
        }
        breakSilence(task);
        pause(here ? LOCAL_PAUSE : SERVER_PAUSE);
      }
    }
  }

  /**
   * Stops the agents of this process. The engine goes after them: it is this command's own, and a
   * start that hangs would otherwise keep Ctrl+C waiting for the whole handshake timeout. The
   * services are looked up now because the context opens nothing after Ctrl+C.
   */
  private Runnable stopHere() {
    Orchestrator agents = context.core().service(Orchestrator.class);
    EngineProcessManager engine = context.core().service(EngineProcessManager.class);
    return () -> {
      agents.interrupt(taskId);
      engine.stop();
    };
  }

  private void explainInterrupt(boolean here) {
    context.interruptNotice("Stopping...");
    if (here) {
      context.interruptReport(
          "Stopped working on task " + id + ".",
          "Go on with it later with 'docgen task resume " + id + "'.");
    } else {
      context.interruptReport(
          "Stopped following task " + id + "; the server goes on with it.",
          "See it with 'docgen task show "
              + id
              + "', or stop it with 'docgen task cancel "
              + id
              + "'.");
    }
  }

  private interface Reader {
    void line(AgentActivityView line);
  }

  /** Reads the activity after the last line seen, to its end. */
  private void read(Reader reader) {
    List<AgentActivityView> page;
    do {
      page = gateway.activity(taskId, seen, AgentActivityLog.MAX_LIMIT);
      for (AgentActivityView line : page) {
        reader.line(line);
        seen = line.sequence();
      }
    } while (page.size() == AgentActivityLog.MAX_LIMIT);
  }

  private void show(AgentActivityView line) {
    switch (line.kind()) {
      case "STARTED" -> say(line.summary() + "...");
      case "TOOL" ->
          say(
              "  "
                  + line.tool()
                  + ": "
                  + line.summary()
                  + (line.outcome().equals("SUCCEEDED")
                      ? ""
                      : " (" + line.outcome().toLowerCase(Locale.ROOT) + ")"));
      default -> {
        // FINISHED: the next line, or the result of the command, already says so.
      }
    }
  }

  private void breakSilence(TaskView task) {
    if (System.nanoTime() - lastWords < SILENCE.toNanos()) {
      return;
    }
    String elapsed =
        Formats.count((int) Duration.ofNanos(System.nanoTime() - started).toSeconds(), "second");
    say(
        task.state().equals(TaskState.CREATED.name())
            ? "Waiting for its turn (" + elapsed + ")..."
            : "Still working (" + elapsed + ")...");
  }

  private void say(String text) {
    context.output().notice(text);
    lastWords = System.nanoTime();
  }

  private void pause(Duration time) {
    try {
      Thread.sleep(time);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CliException(
          ExitCodes.INTERRUPTED, "CANCELLED", "The command was cancelled.", null);
    }
  }

  /**
   * The failure of a task as the failure of the command: same code, and the exit code the CLI gives
   * that cause elsewhere. The request is not lost, so every hint ends in resuming the task.
   */
  private CliException failed(TaskView task) {
    String code = task.failure().code();
    int exitCode =
        switch (code) {
          case "ENGINE_UNAVAILABLE", "PROVIDER_UNAVAILABLE", "TIMEOUT" -> ExitCodes.UNAVAILABLE;
          case "MODEL_NOT_FOUND" -> ExitCodes.NOT_FOUND;
          case "MODEL_NOT_CHOSEN" -> ExitCodes.USAGE;
          case "REPOSITORY_UNAVAILABLE" -> ExitCodes.CONFLICT;
          default -> ExitCodes.FAILURE;
        };
    String resume = "'docgen task resume " + id + "'.";
    String hint =
        switch (code) {
          case "ENGINE_UNAVAILABLE" -> "Run 'docgen status' to see why, then " + resume;
          case "PROVIDER_UNAVAILABLE" -> "Start Ollama, then run " + resume;
          case "MODEL_NOT_FOUND" ->
              "Pull the model with 'ollama pull " + task.model() + "', then run " + resume;
          case "REPOSITORY_UNAVAILABLE" ->
              "Put the repository back where it was registered, then run " + resume;
          case "CONTEXT_TOO_SMALL" ->
              "Ask for less in a new task: this one does not fit the model.";
          default -> "Try again with " + resume;
        };
    return new CliException(
        exitCode, code, "Task " + id + " failed: " + task.failure().message(), hint);
  }
}
