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

  private static final int MAX_LINE = 400;
  private static final int MAX_FILES = 100;

  private TaskReport() {}

  /** Starts with the task's id, so that the same request made twice has two reports. */
  static String title(TaskInfo task) {
    return TaskText.truncate(
        "Task " + task.id().toString().substring(0, 8) + ": " + line(task.request()), 120);
  }

  /**
   * @param operations of this execution
   * @param review the last one of this execution, or null
   * @param ending how the task ended, in the words of its history
   */
  static String body(
      TaskInfo task,
      ExecutionInfo execution,
      List<OperationInfo> operations,
      Changes changes,
      ReviewInfo review,
      String ending) {
    StringBuilder text = new StringBuilder("Completed: ").append(line(ending)).append(".\n");

    text.append("\n## Request\n\n");
    task.request().lines().forEach(row -> text.append("> ").append(row).append('\n'));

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
    List<OperationInfo> checks = ChangedFiles.lastChecks(operations);
    checks.forEach(check ->
        text.append("- ")
            .append(line(check.command().name()))
            .append(check.command().succeeded() ? ": passed\n" : ": failed\n"));
    if (checks.isEmpty()) {
      text.append("None ran.\n");
    }

    text.append("\n## Review\n\n");
    if (review == null) {
      text.append("None.\n");
    } else {
      text.append(
          review.verdict() == null
              ? "Not finished: " + line(review.failureMessage())
              : "Verdict: " + lower(review.verdict()));
      text.append(".\n");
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
    return SecretRedactor.redact(text.toString()).text();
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
    return text == null
        ? ""
        : TaskText.truncate(String.join(" ", text.strip().split("\\s+")), MAX_LINE);
  }
}
