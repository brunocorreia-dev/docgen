package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.OperationDetailView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import io.github.brunocorreiadev.docgen.backend.commands.CommandText;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionSource;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Text of the operations of an execution. What the user approves is what {@link #print} shows, so
 * it leaves nothing out: every file with its whole diff, and a command with all its arguments.
 */
final class OperationFormats {

  /** Paths named in one table cell. */
  private static final int NAMED_FILES = 3;

  private static final int TITLE_COLUMN = 60;

  private OperationFormats() {}

  /** One operation, with its diffs or its command. */
  static void print(Output output, OperationDetailView operation) {
    output.line(
        Style.BOLD,
        "Operation "
            + operation.number()
            + " of task "
            + Formats.shortId(operation.taskId())
            + ": "
            + title(operation)
            + " ("
            + operation.status()
            + ")");
    if (operation.stepIndex() != null) {
      output.line("For step " + operation.stepIndex());
    } else if (operation.command() != null) {
      output.line("Verification, after the last step");
    }
    if (operation.correction() != null) {
      correction(output, operation.correction());
    }
    // The summary of a command is DocGen's own, and the one of a correction is its title.
    if (operation.command() == null
        && operation.correction() == null
        && operation.summary() != null
        && !operation.summary().isBlank()) {
      output.line();
      output.line(Style.BOLD, "What the model says it does");
      output.block(TaskFormats.indent(operation.summary()));
    }
    if (!operation.warnings().isEmpty()) {
      output.line();
      operation.warnings().forEach(warning -> output.line(Style.YELLOW, "[DocGen] " + warning));
    }
    if (operation.command() != null) {
      command(output, operation);
    }
    for (int i = 0; i < operation.files().size(); i++) {
      OperationView.FileView file = operation.files().get(i);
      output.line();
      output.line(
          Style.BOLD,
          file.action().toLowerCase(Locale.ROOT)
              + " "
              + file.path()
              + " (+"
              + file.added()
              + " -"
              + file.removed()
              + ")");
      output.diff(operation.diffs().get(i).diff());
    }
    if (operation.comment() != null && !operation.comment().isBlank()) {
      output.line();
      // Only a rejection carries the user's words; any other comment is DocGen saying what
      // happened.
      boolean rejected = operation.status().equals(OperationStatus.REJECTED.name());
      output.line(Style.BOLD, rejected ? "Your comment" : "What happened");
      output.block(TaskFormats.indent(operation.comment()));
    }
  }

  /** What is wrong, what would be done about it, and what each answer leads to. */
  private static void correction(Output output, OperationView.CorrectionView correction) {
    output.line();
    output.line(Style.BOLD, "What is wrong, as the model sees it");
    output.block(TaskFormats.indent(correction.cause()));
    output.line();
    output.line(Style.BOLD, "The step it would add");
    output.block(TaskFormats.indent(correction.title()));
    output.block(TaskFormats.indent(correction.description()));
    if (!correction.files().isEmpty()) {
      output.line();
      output.field("Files", String.join(", ", correction.files()));
    }
    output.line();
    output.line("Yes changes no file: each change of the step is shown and asked, as the others.");
    output.line(
        correction.source().equals(CorrectionSource.REVIEW.name())
            ? "No keeps the result as it is: the task ends as COMPLETED, with these findings open."
            : "No stops the task as FAILED, which you can resume after solving it yourself.");
  }

  private static void command(Output output, OperationDetailView operation) {
    OperationView.CommandView command = operation.command();
    output.line();
    output.field("Command", command.name());
    output.field("Runs", CommandText.of(command.line()));
    output.field("Time limit", duration(Duration.ofSeconds(command.timeoutSeconds())));
    if (command.outcome() == null) {
      return;
    }
    output.field("Result", ending(command));
    if (operation.output() != null && !operation.output().isBlank()) {
      output.line();
      output.line(
          Style.BOLD, operation.outputCut() ? "Output (only part of it was kept)" : "Output");
      output.block(TaskFormats.indent(operation.output()));
    }
  }

  /** The commands to decide on the operation, for whoever could not be asked. */
  static void decisions(Output output, String taskId, OperationDetailView operation) {
    String reference = Formats.shortId(taskId) + " " + operation.number();
    output.line();
    output.line("Approve: docgen operation approve " + reference);
    output.line("Reject:  docgen operation reject " + reference + " --comment \"<why>\"");
  }

  /** The question an approval answers; it names the act, not only the number. */
  static String question(OperationDetailView operation) {
    String number = " (operation " + operation.number() + ")?";
    return switch (OperationKind.valueOf(operation.kind())) {
      case CHANGE_SET ->
          "Write " + Formats.count(operation.files().size(), "file") + " as shown" + number;
      case DELETION -> "DELETE " + Formats.count(operation.files().size(), "file") + number;
      case COMMAND -> "Run '" + operation.command().name() + "'" + number;
      case CORRECTION -> "Go on with this correction" + number;
    };
  }

  static void table(Output output, List<OperationView> operations) {
    output.table(
        List.of("NUMBER", "STEP", "STATUS", "WHAT"),
        operations.stream()
            .map(operation ->
                List.of(
                    Integer.toString(operation.number()),
                    operation.stepIndex() == null ? "-" : operation.stepIndex().toString(),
                    operation.status(),
                    what(operation)))
            .toList());
  }

  /** Whether the operation changed files of the project. */
  static boolean changedFiles(OperationView operation) {
    return !operation.files().isEmpty() && operation.status().equals(OperationStatus.DONE.name());
  }

  private static String title(OperationDetailView operation) {
    return switch (OperationKind.valueOf(operation.kind())) {
      case CHANGE_SET -> "change " + Formats.count(operation.files().size(), "file");
      case DELETION -> "delete " + Formats.count(operation.files().size(), "file");
      case COMMAND -> "run " + operation.command().name();
      case CORRECTION ->
          operation.correction().source().equals(CorrectionSource.REVIEW.name())
              ? "correct what the review found"
              : "correct what made a verification fail";
    };
  }

  /** The files, the command or the correction of the operation, in a line. */
  static String what(OperationView operation) {
    if (operation.command() != null) {
      OperationView.CommandView command = operation.command();
      return "run "
          + command.name()
          + (command.outcome() == null ? "" : " (" + ending(command) + ")");
    }
    if (operation.correction() != null) {
      return "add a step: " + TaskFormats.firstLine(operation.correction().title(), TITLE_COLUMN);
    }
    String files =
        operation.files().stream()
            .limit(NAMED_FILES)
            .map(file ->
                file.action().toLowerCase(Locale.ROOT)
                    + " "
                    + file.path()
                    + " (+"
                    + file.added()
                    + " -"
                    + file.removed()
                    + ")")
            .collect(Collectors.joining(", "));
    int more = operation.files().size() - NAMED_FILES;
    return more > 0 ? files + " and " + more + " more" : files;
  }

  private static String ending(OperationView.CommandView command) {
    String time =
        command.durationMillis() == null
            ? ""
            : String.format(Locale.ROOT, " after %.1f s", command.durationMillis() / 1000.0);
    return switch (CommandResult.Outcome.valueOf(command.outcome())) {
      case EXITED -> "exit code " + command.exitCode() + time;
      case TIMED_OUT -> "stopped by its time limit" + time;
      case STOPPED -> "stopped" + time;
      case NOT_STARTED -> "could not be started";
    };
  }

  static String duration(Duration time) {
    long seconds = time.toSeconds();
    return seconds % 60 == 0
        ? Formats.count(seconds / 60, "minute")
        : Formats.count(seconds, "second");
  }
}
