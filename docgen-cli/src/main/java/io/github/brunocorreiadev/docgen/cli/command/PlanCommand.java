package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen plan}: read a task's plan, then approve or reject it (B3-T6).
 *
 * <p>The approval is the gate between planning and any change to the repository (D-35), so it is
 * tied to the version the user read: {@code --version N} names it, or the command shows the plan
 * and asks. {@code --yes} never approves a plan, and without a person to ask the command exits with
 * code 6. {@code docgen plan "<request>"}, which creates the task and plans it, arrives with the
 * Planner (B7).
 */
@Command(
    name = "plan",
    description = "Read, approve or reject the plan of a task.",
    subcommands = {PlanCommand.Show.class, PlanCommand.Approve.class, PlanCommand.Reject.class})
public final class PlanCommand implements Callable<Integer> {

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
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
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
      PlanInfo plan = tasks.plan(task.id());
      Output output = context.output();
      if (output.json()) {
        output.json(PlanView.of(plan));
        return ExitCodes.OK;
      }
      print(output, task, plan);
      String id = Formats.shortId(task.id());
      if (awaits(task, plan.version())) {
        output.line();
        output.line("Approve: docgen plan approve " + id + " --version " + plan.version());
        output.line("Reject:  docgen plan reject " + id + " --comment \"<what to change>\"");
      }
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

    private final CliContext context;

    Approve(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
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
        PlanInfo plan = tasks.plan(task.id());
        print(context.output(), task, plan);
        context.output().line();
        if (!context.ask("Approve version " + plan.version() + " of this plan?")) {
          throw TaskCommand.notConfirmed();
        }
        // The version shown, not the one pending when the command started: if they differ, the
        // Core refuses it rather than approving a plan nobody read.
        approved = plan.version();
      }
      TaskInfo after = tasks.approve(task.id(), ApprovalKind.PLAN, approved);
      Output output = context.output();
      if (output.json()) {
        output.json(TaskView.of(after));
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
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen plan reject <task> --comment <text> [--version N]}. */
  @Command(
      name = "reject",
      description = {
        "Reject the plan a task is waiting on; the task goes back to planning with your comment.",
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

    private final CliContext context;

    Reject(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      TaskService tasks = context.core().service(TaskService.class);
      TaskInfo task = new TaskResolver(tasks).resolve(reference);
      requirePendingPlan(task);
      int rejected = version != null ? version : task.pendingApproval().version();
      TaskInfo after = tasks.reject(task.id(), ApprovalKind.PLAN, rejected, comment);
      Output output = context.output();
      if (output.json()) {
        output.json(TaskView.of(after));
      } else {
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
      return ExitCodes.OK;
    }
  }

  /** Whether the task waits for the approval of this version of its plan. */
  private static boolean awaits(TaskInfo task, int version) {
    TaskInfo.PendingApproval pending = task.pendingApproval();
    return pending != null && pending.kind() == ApprovalKind.PLAN && pending.version() == version;
  }

  /**
   * Refuses early, with the task's state, when no plan waits for a decision: the Core would refuse
   * too, but only after the command had shown a plan and asked about it.
   */
  private static void requirePendingPlan(TaskInfo task) {
    TaskInfo.PendingApproval pending = task.pendingApproval();
    if (pending == null || pending.kind() != ApprovalKind.PLAN) {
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
  static void print(Output output, TaskInfo task, PlanInfo plan) {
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
    for (PlanInfo.Step step : plan.steps()) {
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
