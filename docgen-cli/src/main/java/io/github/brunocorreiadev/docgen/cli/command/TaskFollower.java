package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.AgentActivityView;
import io.github.brunocorreiadev.docgen.api.model.ExecutionLogLineView;
import io.github.brunocorreiadev.docgen.api.model.ExecutionView;
import io.github.brunocorreiadev.docgen.api.model.OperationDetailView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.agents.AgentActivityLog;
import io.github.brunocorreiadev.docgen.backend.agents.Orchestrator;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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

  /** Where the agents work. An approved plan waits for the user to run {@code docgen execute}. */
  private static final Set<TaskState> WORKING =
      EnumSet.of(
          TaskState.CREATED,
          TaskState.ANALYZING,
          TaskState.PLANNING,
          TaskState.EXECUTING,
          TaskState.VALIDATING,
          TaskState.REVIEWING);

  /** The agent whose work the execution's log already tells, step by step. */
  private static final String EXECUTOR = "executor";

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

  /** The execution followed, or null while the task has none; and its last log line shown. */
  private UUID execution;

  private int logged;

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
    List<ExecutionView> executions = follower.gateway.executions(follower.taskId);
    if (!executions.isEmpty()) {
      follower.execution = UUID.fromString(executions.getLast().id());
    }
    follower.read();
    return follower;
  }

  /** The execution that was just started: its log is shown from the first line. */
  void executing(ExecutionView started) {
    execution = UUID.fromString(started.id());
    logged = 0;
  }

  /**
   * Follows the task until the agents stop, then reports where it stands: the plan to decide on,
   * the end of its execution, or why it stopped. Whoever is at the terminal is asked about each
   * operation on the way. JSON output has the task, also when it failed: the failure is part of it.
   *
   * @return the exit code of a task that stopped where it should
   * @throws CliException when it failed, was cancelled, or waits for a decision nobody gave
   */
  int run() {
    TaskView task = follow();
    while (TaskFormats.awaitsOperation(task)) {
      decide(task);
      task = follow();
    }
    return report(task);
  }

  /**
   * Shows the operation the task waits for and asks about it. The answer goes with the number of
   * what was shown, so the Core refuses it if something replaced the operation meanwhile.
   */
  private void decide(TaskView task) {
    Output output = context.output();
    if (output.json()) {
      output.json(task);
      throw undecided(task.pendingApproval().version());
    }
    OperationDetailView operation = gateway.operation(taskId, task.pendingApproval().version());
    output.line();
    OperationFormats.print(output, operation);
    if (!context.canAsk()) {
      throw undecided(operation.number());
    }
    context.interruptReport(
        "Task " + id + " waits for your decision on operation " + operation.number() + ".",
        "Go on with 'docgen execute " + id + "'.");
    output.line();
    if (context.ask(OperationFormats.question(operation))) {
      gateway.approveOperation(taskId, operation.number());
      return;
    }
    String comment = context.askText("Why not, or what instead? (empty to decide later)");
    if (comment.isBlank()) {
      throw undecided(operation.number());
    }
    gateway.rejectOperation(taskId, operation.number(), comment);
  }

  /** {@code --yes} does not answer either: an operation is approved by who read it (D-48). */
  private CliException undecided(int number) {
    String reference = id + " " + number;
    return new CliException(
        ExitCodes.APPROVAL_REQUIRED,
        "APPROVAL_REQUIRED",
        "Task " + id + " waits for your decision on operation " + number + ".",
        "Read it with 'docgen operation show "
            + reference
            + "', then run 'docgen operation approve "
            + reference
            + "' or 'docgen operation reject "
            + reference
            + " --comment \"<why>\"'.");
  }

  private int report(TaskView task) {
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
          } else if (task.state().equals(TaskState.COMPLETED.name())) {
            completed(output);
          } else {
            output.line("Task " + id + " is " + TaskFormats.state(task) + ".");
          }
        }
      }
    }
    return ExitCodes.OK;
  }

  /** What the execution did, and who checked it: nobody but the user, until there is a reviewer. */
  private void completed(Output output) {
    output.line(Style.GREEN, "Task " + id + " is COMPLETED.");
    TaskTransitionView last = gateway.transitions(taskId).getLast();
    if (last.reason() != null) {
      output.line(last.reason());
    }
    List<OperationView> operations = gateway.operations(taskId);
    if (operations.isEmpty()) {
      return;
    }
    output.line();
    OperationFormats.table(output, operations);
    if (operations.stream().anyMatch(OperationFormats::changedFiles)) {
      output.line();
      output.line("The changes are in the project's files. DocGen does not commit them.");
    }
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
        read().forEach(line -> say(line.text()));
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

  /** A line for the user, from either of the two records of what happens. */
  private record Line(Instant at, String text) {}

  /**
   * Reads what is new, to its end, in the order it happened: the execution's log says what is done
   * to the project, and the agents' activity what they look at meanwhile.
   */
  private List<Line> read() {
    List<Line> lines = new ArrayList<>();
    if (execution != null) {
      List<ExecutionLogLineView> page;
      do {
        page = gateway.executionLog(execution, logged, ExecutionService.MAX_LOG_LIMIT);
        for (ExecutionLogLineView line : page) {
          lines.add(new Line(Instant.parse(line.at()), line.message()));
          logged = line.sequence();
        }
      } while (page.size() == ExecutionService.MAX_LOG_LIMIT);
    }
    List<AgentActivityView> page;
    do {
      page = gateway.activity(taskId, seen, AgentActivityLog.MAX_LIMIT);
      for (AgentActivityView line : page) {
        String text = text(line);
        if (text != null) {
          lines.add(new Line(Instant.parse(line.at()), text));
        }
        seen = line.sequence();
      }
    } while (page.size() == AgentActivityLog.MAX_LIMIT);
    lines.sort(Comparator.comparing(Line::at)); // Stable: at the same instant, the log goes first.
    return lines;
  }

  /** A line of activity for the user, or null when something else already says it. */
  private static String text(AgentActivityView line) {
    return switch (line.kind()) {
      case "STARTED" -> line.agentId().equals(EXECUTOR) ? null : line.summary() + "...";
      case "TOOL" ->
          "  "
              + line.tool()
              + ": "
              + line.summary()
              + (line.outcome().equals("SUCCEEDED")
                  ? ""
                  : " (" + line.outcome().toLowerCase(Locale.ROOT) + ")");
      // FINISHED: the next line, or the result of the command, already says so.
      default -> null;
    };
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
          case "REPOSITORY_UNAVAILABLE", "WRITE_NOT_ALLOWED" -> ExitCodes.CONFLICT;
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
          case "VALIDATION_FAILED" ->
              "Read its output with 'docgen operation list "
                  + id
                  + "' and 'docgen operation show "
                  + id
                  + " <number>', fix the files, then run "
                  + resume;
          case "WRITE_NOT_ALLOWED" ->
              "Allow it with 'docgen project allow-writes <project>', then run " + resume;
          case "ROLLBACK_INCOMPLETE" ->
              "Those files are not as they were before. Solve what stopped the write (disk space,"
                  + " permissions, a file in use) and finish it with "
                  + resume
                  + " To give it up, restore them yourself and add --replan to that command.";
          case "CONTEXT_TOO_SMALL" ->
              "Ask for less in a new task: this one does not fit the model.";
          default -> "Try again with " + resume;
        };
    return new CliException(
        exitCode, code, "Task " + id + " failed: " + task.failure().message(), hint);
  }
}
