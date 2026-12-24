package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.executions.CommandRun;
import io.github.brunocorreiadev.docgen.backend.executions.CorrectionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import java.util.List;

/**
 * The {@code Operation} schema: something the Executor wants to do, or did, that the user decides
 * on. Without the diffs and the command's output, which can be long: see {@link
 * OperationDetailView}.
 */
public record OperationView(
    String id,
    String taskId,
    String executionId,
    int number,
    Integer stepIndex,
    String kind,
    String status,
    String summary,
    List<String> warnings,
    List<FileView> files,
    CommandView command,
    CorrectionView correction,
    String comment,
    String createdAt,
    String decidedAt,
    String finishedAt) {

  /** The {@code OperationFile} schema. */
  public record FileView(String action, String path, int added, int removed) {}

  /** The {@code OperationCommand} schema: what runs, as it was declared, and how it ended. */
  public record CommandView(
      String name,
      List<String> line,
      long timeoutSeconds,
      boolean preapproved,
      String outcome,
      Integer exitCode,
      Long durationMillis) {

    static CommandView of(CommandRun run) {
      return new CommandView(
          run.name(),
          run.line(),
          run.timeout().toSeconds(),
          run.preapproved(),
          run.outcome() == null ? null : run.outcome().name(),
          run.exitCode(),
          run.duration() == null ? null : run.duration().toMillis());
    }
  }

  /** The {@code OperationCorrection} schema: one more step, which exists only once accepted. */
  public record CorrectionView(
      String source, String cause, String title, String description, List<String> files) {

    static CorrectionView of(CorrectionInfo correction) {
      return new CorrectionView(
          correction.source().name(),
          correction.cause(),
          correction.title(),
          correction.description(),
          correction.files());
    }
  }

  public static OperationView of(OperationInfo operation) {
    return new OperationView(
        operation.id().toString(),
        operation.taskId().toString(),
        operation.executionId().toString(),
        operation.number(),
        operation.stepIndex(),
        operation.kind().name(),
        operation.status().name(),
        operation.summary(),
        operation.warnings(),
        operation.files().stream()
            .map(file ->
                new FileView(file.action().name(), file.path(), file.added(), file.removed()))
            .toList(),
        operation.command() == null ? null : CommandView.of(operation.command()),
        operation.correction() == null ? null : CorrectionView.of(operation.correction()),
        operation.comment(),
        ExecutionView.text(operation.createdAt()),
        ExecutionView.text(operation.decidedAt()),
        ExecutionView.text(operation.finishedAt()));
  }
}
