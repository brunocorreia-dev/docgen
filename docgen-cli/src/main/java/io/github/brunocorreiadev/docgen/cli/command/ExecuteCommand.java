package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ExecutionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * {@code docgen execute <task>}: carry out an approved plan, asking about each operation (D-48).
 *
 * <p>The same command starts an execution and goes on with one that waits for a decision, so that
 * whoever closed the terminal in the middle has one thing to remember.
 */
@Command(
    name = "execute",
    description = {
      "Carry out the approved plan of a task, step by step.",
      "Shows each change as a diff, and each command, and asks before doing it; --yes does not"
          + " answer. Run it again to go on with a task that waits for a decision.",
      "The project must allow writes: 'docgen project allow-writes'. Nothing is committed to Git."
    })
public final class ExecuteCommand implements Callable<Integer> {

  @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
  String reference;

  private final CliContext context;

  ExecuteCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    Gateway gateway = context.gateway();
    TaskView task = new TaskResolver(gateway).resolve(reference);
    TaskFollower follower = TaskFollower.fromNow(context, task);
    if (!goesOn(task)) {
      requireApproved(task);
      ExecutionView started = gateway.execute(UUID.fromString(task.id()));
      follower.executing(started);
    }
    return follower.run();
  }

  /** Whether the task is already being executed, and only has to be followed. */
  private static boolean goesOn(TaskView task) {
    return TaskFormats.awaitsOperation(task)
        || switch (TaskState.valueOf(task.state())) {
          case EXECUTING, VALIDATING, REVIEWING -> true;
          default -> false;
        };
  }

  /** The Core refuses these too; here the answer says which command the task needs instead. */
  private static void requireApproved(TaskView task) {
    if (task.state().equals(TaskState.APPROVED.name())) {
      return;
    }
    String id = Formats.shortId(task.id());
    String hint;
    if (TaskFormats.awaitsPlan(task)) {
      hint = "Read its plan with 'docgen plan show " + id + "' and approve it first.";
    } else if (TaskFormats.canResume(task)) {
      hint = "Go on with it with 'docgen task resume " + id + "'.";
    } else {
      hint = "See it with 'docgen task show " + id + "'.";
    }
    throw new CliException(
        ExitCodes.CONFLICT,
        "INVALID_STATE",
        "Task " + id + " has no approved plan to execute: it is " + TaskFormats.state(task) + ".",
        hint);
  }
}
