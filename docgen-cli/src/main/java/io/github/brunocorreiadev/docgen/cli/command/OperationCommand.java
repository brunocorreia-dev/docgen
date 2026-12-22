package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.OperationDetailView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen operation}: what an execution changed, ran or wants to do, and the decisions about
 * it without a terminal. {@code docgen execute} asks the same questions to whoever is at one.
 *
 * <p>Approving takes the operation's number: it is the proof of what was read, so a script cannot
 * approve something that replaced it (D-48).
 */
@Command(
    name = "operation",
    description = "Read, approve or reject what an execution wants to do.",
    subcommands = {
      OperationCommand.ListOperations.class,
      OperationCommand.Show.class,
      OperationCommand.Approve.class,
      OperationCommand.Reject.class
    })
public final class OperationCommand implements Callable<Integer> {

  private static final String NUMBER_DESCRIPTION =
      "Number of the operation, from 'docgen operation list'.";

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** {@code docgen operation list <task>}. */
  @Command(name = "list", description = "List the operations of a task, oldest first.")
  static final class ListOperations implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    ListOperations(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      List<OperationView> operations = gateway.operations(UUID.fromString(task.id()));
      Output output = context.output();
      if (output.json()) {
        output.json(operations);
      } else if (operations.isEmpty()) {
        output.line("No operations: the task was not executed, or has proposed nothing yet.");
      } else {
        OperationFormats.table(output, operations);
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen operation show <task> <number>}. */
  @Command(
      name = "show",
      description = {
        "Show an operation: the diff of each file, the command and its output, or the correction"
            + " it asks for.",
        "The diff shows the files as they are, with any secret they have."
      })
  static final class Show implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    @Parameters(index = "1", paramLabel = "<number>", description = NUMBER_DESCRIPTION)
    int number;

    private final CliContext context;

    Show(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      OperationDetailView operation = gateway.operation(UUID.fromString(task.id()), number);
      Output output = context.output();
      if (output.json()) {
        output.json(operation);
        return ExitCodes.OK;
      }
      OperationFormats.print(output, operation);
      if (awaits(task, number)) {
        OperationFormats.decisions(output, task.id(), operation);
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen operation approve <task> <number>}. */
  @Command(
      name = "approve",
      description = {
        "Approve an operation you have read, by its number.",
        "It is carried out, and the execution goes on until it needs you again."
      })
  static final class Approve implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    @Parameters(index = "1", paramLabel = "<number>", description = NUMBER_DESCRIPTION)
    int number;

    private final CliContext context;

    Approve(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      requirePending(task);
      TaskFollower follower = TaskFollower.fromNow(context, task);
      gateway.approveOperation(UUID.fromString(task.id()), number);
      if (!context.output().json()) {
        context.output().line(Style.GREEN, "Approved operation " + number + ".");
      }
      return follower.run();
    }
  }

  /** {@code docgen operation reject <task> <number> --comment <text>}. */
  @Command(
      name = "reject",
      description = {
        "Reject an operation; nothing of it is done.",
        "After a rejected change the agents propose another one with your comment. A rejected"
            + " deletion or command is left out, and the execution goes on. A rejected correction"
            + " ends the task."
      })
  static final class Reject implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    @Parameters(index = "1", paramLabel = "<number>", description = NUMBER_DESCRIPTION)
    int number;

    @Option(
        names = "--comment",
        required = true,
        paramLabel = "<text>",
        description = "Why, or what to do instead (up to 4000 characters).")
    String comment;

    private final CliContext context;

    Reject(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      requirePending(task);
      TaskFollower follower = TaskFollower.fromNow(context, task);
      gateway.rejectOperation(UUID.fromString(task.id()), number, comment);
      if (!context.output().json()) {
        context.output().line(Style.GREEN, "Rejected operation " + number + ".");
      }
      return follower.run();
    }
  }

  private static boolean awaits(TaskView task, int number) {
    return TaskFormats.awaitsOperation(task) && task.pendingApproval().version() == number;
  }

  private static void requirePending(TaskView task) {
    if (!TaskFormats.awaitsOperation(task)) {
      String id = Formats.shortId(task.id());
      throw new CliException(
          ExitCodes.CONFLICT,
          "INVALID_STATE",
          "Task "
              + id
              + " is not waiting for a decision on an operation: it is "
              + TaskFormats.state(task)
              + ".",
          "See it with 'docgen task show " + id + "'.");
    }
  }
}
