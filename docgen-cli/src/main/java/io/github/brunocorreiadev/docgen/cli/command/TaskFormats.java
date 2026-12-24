package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Text of tasks shared by {@code docgen task} and {@code docgen plan}. Every value goes through
 * {@link Output}, which escapes control characters: a request or a plan is text from a person or a
 * model and must not drive the terminal.
 *
 * <p>They read the API's {@code Task} document, not the Core's record: the same code prints a task
 * whether this process or the server produced it.
 */
final class TaskFormats {

  private TaskFormats() {}

  /** The state, with what it waits for or why it failed: {@code WAITING_APPROVAL (plan v2)}. */
  static String state(TaskView task) {
    String state = task.state();
    if (task.pendingApproval() != null) {
      TaskView.PendingApprovalView pending = task.pendingApproval();
      return state
          + (pending.kind().equals(ApprovalKind.OPERATION.name()) ? " (operation " : " (plan v")
          + pending.version()
          + ")";
    }
    if (task.failure() != null) {
      return state + " (" + task.failure().code() + ")";
    }
    return state;
  }

  /** {@code 2 of 5 steps}, or {@code no plan yet} before the first plan. */
  static String progress(TaskView.ProgressView progress) {
    if (progress.totalSteps() == null) {
      return "no plan yet";
    }
    return progress.completedSteps() + " of " + Formats.count(progress.totalSteps(), "step");
  }

  /** A UTC instant to the second, as in the JSON output but shorter. */
  static String time(Instant instant) {
    return instant.truncatedTo(ChronoUnit.SECONDS).toString();
  }

  /** The same, for an ISO 8601 timestamp of the API. */
  static String time(String timestamp) {
    return time(Instant.parse(timestamp));
  }

  /** Whether the state is final (COMPLETED, FAILED or CANCELLED): nothing changes the task. */
  static boolean isFinal(TaskView task) {
    return TaskState.valueOf(task.state()).isFinal();
  }

  /** Whether the task waits for a decision on a plan. */
  static boolean awaitsPlan(TaskView task) {
    return task.pendingApproval() != null
        && task.pendingApproval().kind().equals(ApprovalKind.PLAN.name());
  }

  /** Whether the task waits for a decision on something its execution wants to do. */
  static boolean awaitsOperation(TaskView task) {
    return task.pendingApproval() != null
        && task.pendingApproval().kind().equals(ApprovalKind.OPERATION.name());
  }

  /** Whether the task stopped for a cause that can be fixed. */
  static boolean canResume(TaskView task) {
    return task.state().equals(TaskState.FAILED.name())
        && task.failure() != null
        && task.failure().recoverable();
  }

  /** Whether the task stopped because its result did not pass the project's verifications. */
  static boolean failedVerification(TaskView task) {
    return task.failure() != null
        && (task.failure().code().equals(TaskWorkflow.VALIDATION_FAILED)
            || task.failure().code().equals(TaskWorkflow.ITERATION_LIMIT));
  }

  /** The first line of a text, cut to {@code max} characters, for a table cell. */
  static String firstLine(String text, int max) {
    String line = text.lines().findFirst().orElse("").strip();
    boolean cut = line.length() > max || text.strip().lines().count() > 1;
    if (line.length() > max) {
      int end = max - 1;
      // Never split a surrogate pair: half an emoji is not a character.
      if (Character.isHighSurrogate(line.charAt(end - 1))) {
        end--;
      }
      line = line.substring(0, end);
    }
    return cut ? line + "…" : line;
  }

  /** The fields of {@code docgen task show}, also printed after a command changes a task. */
  static void details(Output output, TaskView task, String projectName) {
    output.field("Task", task.id());
    output.field("Project", projectName + " (" + task.projectId() + ")");
    output.field("State", state(task));
    if (task.model() != null) {
      output.field("Model", task.model());
    }
    output.field("Progress", progress(task.progress()));
    if (task.progress().currentStep() != null) {
      output.field("Current step", task.progress().currentStep());
    }
    if (task.failure() != null) {
      TaskView.FailureView failure = task.failure();
      output.field("Failure", failure.message());
      output.field("Recoverable", failure.recoverable() ? "yes" : "no");
    }
    output.field("Created", time(task.createdAt()));
    output.field("Updated", time(task.updatedAt()));
    output.line();
    output.line(Style.BOLD, "Request");
    output.block(indent(task.request()));
  }

  /** What the user can do next with the task, as commands to copy. */
  static void next(Output output, TaskView task) {
    String id = Formats.shortId(task.id());
    output.line();
    if (awaitsPlan(task)) {
      output.line(
          "Next: read the plan with 'docgen plan show " + id + "', then approve or reject it");
    } else if (awaitsOperation(task)) {
      output.line("Next: read operation " + task.pendingApproval().version() + " and decide with");
      output.line("      docgen execute " + id);
    } else if (task.state().equals(TaskState.APPROVED.name())) {
      output.line("Next: docgen execute " + id);
    } else if (canResume(task)) {
      output.line("Next: docgen task resume " + id);
      if (failedVerification(task)) {
        output.line("      or docgen debug " + id + ", to look for the cause again");
      }
    } else if (!isFinal(task)) {
      output.line("History: docgen task history " + id + "    Cancel: docgen task cancel " + id);
    } else if (task.state().equals(TaskState.COMPLETED.name())) {
      output.line("History: docgen task history " + id + "    Review: docgen review " + id);
    } else {
      output.line("History: docgen task history " + id);
    }
  }

  /** Two spaces before every line, so text from the task stands apart from the labels. */
  static String indent(String text) {
    StringBuilder indented = new StringBuilder();
    text.lines().forEach(line -> indented.append("  ").append(line).append('\n'));
    return indented.toString();
  }
}
