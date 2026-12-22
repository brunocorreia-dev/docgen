package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.UnifiedDiff;
import java.util.List;

/**
 * The {@code OperationDetail} schema: every field of {@code Operation}, flat, plus what the user
 * reads before deciding (the diffs) and after a command ran (its output).
 *
 * <p>The diffs show the files as they are, secrets included: the user must see what they approve.
 */
public record OperationDetailView(
    String id,
    String taskId,
    String executionId,
    int number,
    Integer stepIndex,
    String kind,
    String status,
    String summary,
    List<String> warnings,
    List<OperationView.FileView> files,
    OperationView.CommandView command,
    OperationView.CorrectionView correction,
    String comment,
    String createdAt,
    String decidedAt,
    String finishedAt,
    List<DiffView> diffs,
    String output,
    boolean outputCut) {

  /** The {@code FileDiff} schema, in the order of {@code files}. */
  public record DiffView(String path, String diff) {}

  public static OperationDetailView of(OperationInfo operation, List<FileChange> changes) {
    OperationView view = OperationView.of(operation);
    return new OperationDetailView(
        view.id(),
        view.taskId(),
        view.executionId(),
        view.number(),
        view.stepIndex(),
        view.kind(),
        view.status(),
        view.summary(),
        view.warnings(),
        view.files(),
        view.command(),
        view.correction(),
        view.comment(),
        view.createdAt(),
        view.decidedAt(),
        view.finishedAt(),
        changes.stream()
            .map(change ->
                new DiffView(change.path(), UnifiedDiff.of(change.before(), change.after()).text()))
            .toList(),
        operation.command() == null ? null : operation.command().output(),
        operation.command() != null && operation.command().outputCut());
  }
}
