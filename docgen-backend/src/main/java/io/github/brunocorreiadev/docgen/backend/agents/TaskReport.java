package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.StepInfo;
import io.github.brunocorreiadev.docgen.backend.executions.StepOrigin;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.List;
import java.util.Locale;

/**
 * What a finished task did, as a note of the memory (D-49). Put together from the records, never
 * written by a model. Titles and findings in it came from one, so each stays within its line: none
 * can pass for a section of the report.
 */
final class TaskReport {

  private static final int MAX_TITLE = 120;
  private static final int MAX_LINE = 400;
  private static final int MAX_FILES = 100;
  private static final String NOT_KNOWN = "not known to hold for these files";

  private TaskReport() {}

  /**
   * Starts with the task's id, so that the same request made twice has two reports. The title goes
   * further than the body: it is also the name of the note's file in the vault.
   */
  static String title(TaskInfo task) {
    String start = "Task " + task.id().toString().substring(0, 8) + ": ";
    return start + line(task.request(), MAX_TITLE - start.length());
  }

  /**
   * @param operations of this execution
   * @param known what holds for the files as the task leaves them
   * @param ending how the task ended, in the words of its history
   */
  static String body(
      TaskInfo task,
      ExecutionInfo execution,
      List<OperationInfo> operations,
      Changes changes,
      ResultEvidence.Known known,
      String ending) {
    StringBuilder text = new StringBuilder("Completed: ").append(line(ending)).append(".\n");

    text.append("\n## Request\n\n");
    // Before the quote marks: they would stand between the name of a secret and its value.
    redacted(task.request()).lines().forEach(row -> text.append("> ").append(row).append('\n'));

    text.append("\n## Steps\n\n");
    for (StepInfo step : execution.steps()) {
      text.append(step.index()).append(". ").append(line(step.title()));
      if (step.origin() != StepOrigin.PLAN) {
        text.append(" (").append(lower(step.origin())).append(')');
      }
      text.append(": ").append(lower(step.state())).append('\n');
    }

    text.append("\n## Files\n\n");
    changes.files().stream()
        .limit(MAX_FILES)
        .forEach(file ->
            text.append("- ")
                .append(lower(file.action()))
                .append(' ')
                .append(file.path())
                .append('\n'));
    changes.unreadable().stream()
        .limit(MAX_FILES)
        .forEach(path -> text.append("- changed ").append(path).append('\n'));
    if (changes.files().size() > MAX_FILES) {
      text.append("- and ").append(changes.files().size() - MAX_FILES).append(" more\n");
    }
    if (changes.isEmpty()) {
      text.append("None is different from before.\n");
    }

    text.append("\n## Verifications\n\n");
    verifications(text, known.verifications());

    text.append("\n## Review\n\n");
    ReviewInfo review = known.review();
    if (review == null) {
      text.append("None.\n");
    } else {
      text.append(
          review.verdict() == null
              ? "Not finished: " + line(review.failureMessage())
              : "Verdict: " + lower(review.verdict()));
      text.append(known.reviewOutdated() ? ", " + NOT_KNOWN + ".\n" : ".\n");
      review.findings().forEach(finding -> text.append("- ").append(finding(finding)).append('\n'));
    }

    List<OperationInfo> refused =
        operations.stream()
            .filter(operation -> operation.status() == OperationStatus.REJECTED)
            .toList();
    if (!refused.isEmpty()) {
      text.append("\n## What the user refused\n\n");
      refused.forEach(operation ->
          text.append("- ")
              .append(line(operation.summary()))
              .append(" — \"")
              .append(line(operation.comment()))
              .append("\"\n"));
    }
    // A second look, at what only the whole text shows. Each part was redacted before it was cut.
    return redacted(text.toString());
  }

  /**
   * The note outlives the files it is about, and agents read it in later tasks: so it says what its
   * results are about, and an earlier result is never told as if it were of the final files.
   */
  private static void verifications(StringBuilder text, Verifications verifications) {
    if (verifications.current().isEmpty() && verifications.missing().isEmpty()) {
      text.append("None ran.\n");
      return;
    }
    text.append("About the files as this task left them, not about any later change.\n\n");
    verifications.current().forEach(run -> row(text, run, ""));
    verifications.outdated().forEach(run -> row(text, run, " earlier, " + NOT_KNOWN));
    verifications
        .notRun()
        .forEach(name -> text.append("- ").append(line(name)).append(": did not run\n"));
  }

  private static void row(StringBuilder text, OperationInfo run, String reservation) {
    text.append("- ")
        .append(line(run.command().name()))
        .append(run.command().succeeded() ? ": passed" : ": failed")
        .append(reservation)
        .append('\n');
  }

  private static String finding(Finding finding) {
    return finding.severity()
        + " "
        + lower(finding.category())
        + (finding.path() == null ? "" : ", " + line(finding.path()))
        + ": "
        + line(finding.message());
  }

  private static String lower(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
  }

  private static String line(String text) {
    return line(text, MAX_LINE);
  }

  /**
   * One line of text that the user or a model wrote. The order matters: the secrets go first, out
   * of the text as it was written, because half a value is no longer one the rules know.
   */
  private static String line(String text, int max) {
    if (text == null) {
      return "";
    }
    String line = String.join(" ", redacted(text).strip().split("\\s+"));
    String cut = TaskText.truncate(line, max);
    int mark = line.lastIndexOf(SecretRedactor.PLACEHOLDER, cut.length() - 1);
    if (mark >= 0 && mark + SecretRedactor.PLACEHOLDER.length() > cut.length()) {
      cut = cut.substring(0, mark); // Not half a placeholder either.
    }
    return cut.stripTrailing();
  }

  private static String redacted(String text) {
    return SecretRedactor.redact(text).text();
  }
}
