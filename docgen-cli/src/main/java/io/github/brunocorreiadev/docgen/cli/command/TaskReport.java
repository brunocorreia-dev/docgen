package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ExecutionView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.ReviewView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Markdown;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything DocGen recorded of a task, from the request to the reviews, for {@code docgen task
 * report}. The parts are the documents of the API, with the names of files and no content: a diff
 * or the output of a command is read with {@code docgen operation show}.
 *
 * @param project name of the project
 * @param plan the latest version; null before the first
 */
record TaskReport(
    String project,
    TaskView task,
    PlanView plan,
    List<ExecutionView> executions,
    List<OperationView> operations,
    List<ReviewView> reviews,
    List<TaskTransitionView> history) {

  static TaskReport of(CliContext context, TaskView task, String project) {
    Gateway gateway = context.gateway();
    UUID id = UUID.fromString(task.id());
    return new TaskReport(
        project,
        task,
        plan(context, id),
        gateway.executions(id),
        gateway.operations(id),
        gateway.reviews(id),
        gateway.transitions(id));
  }

  /** A task without a plan is a task at its start, not a failure. */
  private static PlanView plan(CliContext context, UUID task) {
    try {
      return context.gateway().plan(task);
    } catch (RuntimeException e) {
      if (context.explain(e).exitCode() == ExitCodes.NOT_FOUND) {
        return null;
      }
      throw e;
    }
  }

  Markdown toMarkdown() {
    Markdown document =
        new Markdown()
            .heading(1, "Task " + Formats.shortId(task.id()))
            .table(List.of("Item", "Value"), facts())
            .heading(2, "Request")
            .quote(task.request());
    if (task.failure() != null) {
      document
          .heading(2, "Why it stopped")
          .paragraph(task.failure().message())
          .paragraph(
              task.failure().recoverable()
                  ? "It can go on once the cause is solved: docgen task resume "
                      + Formats.shortId(task.id())
                  : "It cannot go on.");
    }
    plan(document);
    executions(document);
    operations(document);
    reviews(document);
    document
        .heading(2, "History")
        .table(
            List.of("At", "From", "To", "By", "Reason"),
            history.stream()
                .map(change ->
                    List.of(
                        TaskFormats.time(change.at()),
                        known(change.from()),
                        change.to(),
                        change.actor(),
                        known(change.reason())))
                .toList());
    return document;
  }

  private List<List<String>> facts() {
    return List.of(
        List.of("Project", project),
        List.of("Task", task.id()),
        List.of("State", TaskFormats.state(task)),
        List.of("Progress", TaskFormats.progress(task.progress())),
        List.of("Model", known(task.model())),
        List.of("Created", TaskFormats.time(task.createdAt())),
        List.of("Updated", TaskFormats.time(task.updatedAt())));
  }

  private void plan(Markdown document) {
    if (plan == null) {
      document.heading(2, "Plan").paragraph("There is no plan yet.");
      return;
    }
    document.heading(2, "Plan, version " + plan.version()).quote(plan.summary());
    document.table(
        List.of("Step", "What", "Files"),
        plan.steps().stream()
            .map(step ->
                List.of(
                    Integer.toString(step.index()),
                    step.title() + ". " + step.description(),
                    String.join(", ", step.files())))
            .toList());
    if (!plan.risks().isEmpty()) {
      document.heading(3, "Risks").bullets(plan.risks());
    }
    if (!plan.acceptanceCriteria().isEmpty()) {
      document.heading(3, "Accepted when").bullets(plan.acceptanceCriteria());
    }
  }

  private void executions(Markdown document) {
    for (ExecutionView execution : executions) {
      document
          .heading(
              2,
              "Execution "
                  + execution.number()
                  + ", of the plan version "
                  + execution.planVersion()
                  + ": "
                  + execution.state())
          .table(
              List.of("Step", "From", "What", "State", "Result"),
              execution.steps().stream()
                  .map(step ->
                      List.of(
                          Integer.toString(step.index()),
                          step.origin(),
                          step.title(),
                          step.state(),
                          known(step.summary())))
                  .toList());
    }
  }

  private void operations(Markdown document) {
    if (operations.isEmpty()) {
      return;
    }
    document
        .heading(2, "Operations")
        .paragraph("What DocGen changed, ran or asked to do, in this order.")
        .table(
            List.of("Number", "Step", "Status", "What", "Decided", "Your comment"),
            operations.stream()
                .map(operation ->
                    List.of(
                        Integer.toString(operation.number()),
                        operation.stepIndex() == null ? "-" : operation.stepIndex().toString(),
                        operation.status(),
                        OperationFormats.what(operation),
                        operation.decidedAt() == null
                            ? "-"
                            : TaskFormats.time(operation.decidedAt()),
                        known(operation.comment())))
                .toList());
  }

  private void reviews(Markdown document) {
    for (ReviewView review : reviews) {
      document.heading(
          2,
          "Review "
              + review.number()
              + ", by "
              + known(review.model())
              + ": "
              + Objects.requireNonNullElse(review.verdict(), review.state()));
      if (review.summary() != null && !review.summary().isBlank()) {
        document.quote(review.summary());
      }
      if (review.failure() != null) {
        document.paragraph(review.failure().message());
      }
      if (!review.findings().isEmpty()) {
        document.table(
            List.of("Severity", "Category", "File", "Finding", "Suggestion", "Found by"),
            review.findings().stream()
                .map(finding ->
                    List.of(
                        finding.severity(),
                        finding.category(),
                        known(finding.path()),
                        finding.message(),
                        known(finding.suggestion()),
                        finding.source()))
                .toList());
      }
    }
  }

  private static String known(String value) {
    return Objects.requireNonNullElse(value, "-");
  }
}
