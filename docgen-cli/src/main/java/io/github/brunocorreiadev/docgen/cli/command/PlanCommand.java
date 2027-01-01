package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.TaskCreate;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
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
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen plan}: ask for a plan, read it, then approve or reject it.
 *
 * <p>{@code docgen plan "<request>"} creates a task and waits for its plan. Planning only reads the
 * project; nothing is changed before a plan is approved and {@code docgen execute} is run.
 *
 * <p>The approval is the gate between planning and any change to the repository (D-35), so it is
 * tied to the version the user read: {@code --version N} names it, or the command shows the plan
 * and asks. {@code --yes} never approves a plan, and without a person to ask the command exits with
 * code 6.
 */
@Command(
    name = "plan",
    description = {
      "Plan a change to a project, or read, approve or reject a plan.",
      "docgen plan \"<request>\" creates a task and shows the plan the agents make for it."
          + " Planning only reads the project."
    },
    subcommands = {PlanCommand.Show.class, PlanCommand.Approve.class, PlanCommand.Reject.class})
public final class PlanCommand implements Callable<Integer> {

  @Spec CommandSpec spec;

  @Parameters(
      arity = "0..1",
      paramLabel = "<request>",
      description = "What you want done, in quotes (up to 8000 characters).")
  String request;

  @Option(
      names = "--project",
      paramLabel = "<project>",
      description =
          "Project to work on: id, start of the id, name or directory (default: the project of the"
              + " current directory).")
  String project;

  @Option(
      names = "--model",
      paramLabel = "<name>",
      description = "Model to use (default: the one in the settings).")
  String model;

  private final CliContext context;

  PlanCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    if (request == null) {
      spec.commandLine().usage(spec.commandLine().getErr());
      return ExitCodes.USAGE;
    }
    checkRequest();
    Gateway gateway = context.gateway();
    ProjectView target = new ProjectResolver(gateway, context.workingDirectory()).resolve(project);
    TaskView task =
        gateway.createTask(new TaskCreate(UUID.fromString(target.id()), request, model));
    context
        .output()
        .notice(
            "Task "
                + Formats.shortId(task.id())
                + " on "
                + target.name()
                + ", with "
                + task.model());
    return TaskFollower.ofNew(context, task).run();
  }

  /** What the Core would refuse too, but with the names of the API's fields. */
  private void checkRequest() {
    if (request.isBlank()) {
      throw CliException.usage("The request is empty.", "Say what you want done, in quotes.");
    }
    if (request.length() > TaskService.MAX_REQUEST_LENGTH) {
      throw CliException.usage(
          "The request is longer than " + TaskService.MAX_REQUEST_LENGTH + " characters.",
          "Ask for one change at a time.");
    }
    // A mistyped subcommand must not become a task: 'docgen plan aprove' asks for nothing.
    if (request.strip().chars().allMatch(c -> c < 128 && (Character.isLetter(c) || c == '-'))) {
      throw CliException.usage(
          "'" + request.strip() + "' is not a command of 'docgen plan', nor a request.",
          "A request is a sentence, in quotes; 'docgen plan --help' lists the commands.");
    }
    if (model != null && (model.isBlank() || model.length() > TaskService.MAX_MODEL_LENGTH)) {
      throw CliException.usage(
          "Invalid model name: '" + model.strip() + "'.", "Use the name 'ollama list' shows.");
    }
  }

  /**
   * The {@code --help} of a command with its own {@code --version}. Picocli gives the standard
   * options to a command all together, and none of them when one of their names is taken.
   */
  static final class OwnHelp {

    @Option(
        names = {"-h", "--help"},
        usageHelp = true,
        description = "Show this help message and exit.")
    private boolean requested;
  }

  /** {@code docgen plan show <task>}: the latest version of the plan. */
  @Command(name = "show", description = "Show the latest plan of a task.")
  static final class Show implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    private final CliContext context;

    Show(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      PlanView plan = gateway.plan(UUID.fromString(task.id()));
      Output output = context.output();
      if (output.json()) {
        output.json(plan);
        return ExitCodes.OK;
      }
      showPending(output, task, plan);
      return ExitCodes.OK;
    }
  }

  /** {@code docgen plan approve <task> [--version N]}. */
  @Command(
      name = "approve",
      description = {
        "Approve the plan a task is waiting on.",
        "Without --version, shows the plan and asks; --yes does not approve plans."
      })
  static final class Approve implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    @Option(
        names = "--version",
        paramLabel = "<n>",
        description =
            "Version of the plan you read, from 'docgen plan show'. If the plan changed since,"
                + " nothing is approved.")
    Integer version;

    @Mixin private final OwnHelp help = new OwnHelp();

    private final CliContext context;

    Approve(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      UUID taskId = UUID.fromString(task.id());
      String id = Formats.shortId(task.id());
      requirePendingPlan(task);
      int approved;
      if (version != null) {
        // The version is the proof of what was read; the Core refuses it with APPROVAL_OUTDATED
        // if a newer plan replaced it in between.
        approved = version;
      } else {
        if (!context.canAsk()) {
          throw new CliException(
              ExitCodes.APPROVAL_REQUIRED,
              "APPROVAL_REQUIRED",
              "Approving a plan needs the version you read, and --yes does not give it.",
              "Read it with 'docgen plan show "
                  + id
                  + "', then run 'docgen plan approve "
                  + id
                  + " --version <n>'.");
        }
        PlanView plan = gateway.plan(taskId);
        print(context.output(), task, plan);
        context.output().line();
        if (!context.ask("Approve version " + plan.version() + " of this plan?")) {
          throw TaskCommand.notConfirmed();
        }
        // The version shown, not the one pending when the command started: if they differ, the
        // Core refuses it rather than approving a plan nobody read.
        approved = plan.version();
      }
      TaskView after = gateway.approvePlan(taskId, approved);
      Output output = context.output();
      if (output.json()) {
        output.json(after);
      } else {
        output.line(
            Style.GREEN,
            "Approved version "
                + approved
                + " of the plan. Task "
                + id
                + " is "
                + after.state()
                + ".");
        output.line("Next: docgen execute " + id);
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen plan reject <task> --comment <text> [--version N]}. */
  @Command(
      name = "reject",
      description = {
        "Reject the plan a task is waiting on; the agents plan again with your comment.",
        "Waits for the new plan and shows it.",
        "Rejecting changes no file, so it does not ask for confirmation."
      })
  static final class Reject implements Callable<Integer> {

    @Parameters(paramLabel = "<task>", description = TaskCommand.TASK_DESCRIPTION)
    String reference;

    @Option(
        names = "--comment",
        required = true,
        paramLabel = "<text>",
        description = "What to change in the plan (up to 4000 characters).")
    String comment;

    @Option(
        names = "--version",
        paramLabel = "<n>",
        description = "Version of the plan you read (default: the one waiting for approval).")
    Integer version;

    @Mixin private final OwnHelp help = new OwnHelp();

    private final CliContext context;

    Reject(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      TaskView task = new TaskResolver(gateway).resolve(reference);
      requirePendingPlan(task);
      int rejected = version != null ? version : task.pendingApproval().version();
      TaskFollower follower = TaskFollower.fromNow(context, task);
      TaskView after = gateway.rejectPlan(UUID.fromString(task.id()), rejected, comment);
      Output output = context.output();
      if (!output.json()) {
        output.line(
            Style.GREEN,
            "Rejected version "
                + rejected
                + " of the plan. Task "
                + Formats.shortId(task.id())
                + " is "
                + after.state()
                + ".");
      }
      return follower.run();
    }
  }

  /** The plan, and the commands to decide on it when the task waits for that. */
  static void showPending(Output output, TaskView task, PlanView plan) {
    print(output, task, plan);
    if (awaits(task, plan.version())) {
      String id = Formats.shortId(task.id());
      output.line();
      output.line("Approve: docgen plan approve " + id + " --version " + plan.version());
      output.line("Reject:  docgen plan reject " + id + " --comment \"<what to change>\"");
    }
  }

  /** Whether the task waits for the approval of this version of its plan. */
  private static boolean awaits(TaskView task, int version) {
    return TaskFormats.awaitsPlan(task) && task.pendingApproval().version() == version;
  }

  /**
   * Refuses early, with the task's state, when no plan waits for a decision: the Core would refuse
   * too, but only after the command had shown a plan and asked about it.
   */
  private static void requirePendingPlan(TaskView task) {
    if (!TaskFormats.awaitsPlan(task)) {
      throw new CliException(
          ExitCodes.CONFLICT,
          "INVALID_STATE",
          "Task "
              + Formats.shortId(task.id())
              + " is not waiting for a plan approval: it is "
              + TaskFormats.state(task)
              + ".",
          "See it with 'docgen task show " + Formats.shortId(task.id()) + "'.");
    }
  }

  /** The plan as text: summary, steps with their files, risks and acceptance criteria. */
  static void print(Output output, TaskView task, PlanView plan) {
    output.line(
        Style.BOLD,
        "Plan v"
            + plan.version()
            + " for task "
            + Formats.shortId(task.id())
            + " ("
            + TaskFormats.state(task)
            + ")");
    output.line();
    output.line(Style.BOLD, "Summary");
    output.block(TaskFormats.indent(plan.summary()));
    output.line();
    output.line(Style.BOLD, "Steps");
    for (PlanView.StepView step : plan.steps()) {
      output.line("  " + step.index() + ". " + step.title());
      step.description().lines().forEach(line -> output.line("     " + line));
      if (!step.files().isEmpty()) {
        output.line("     Files: " + String.join(", ", step.files()));
      }
    }
    list(output, "Risks", plan.risks());
    list(output, "Acceptance criteria", plan.acceptanceCriteria());
  }

  private static void list(Output output, String title, List<String> items) {
    output.line();
    output.line(Style.BOLD, title);
    if (items.isEmpty()) {
      output.line("  (none)");
    }
    for (String item : items) {
      // An item may span lines; only its first line carries the bullet.
      List<String> lines = item.lines().toList();
      for (int i = 0; i < lines.size(); i++) {
        output.line((i == 0 ? "  - " : "    ") + lines.get(i));
      }
    }
  }
}
