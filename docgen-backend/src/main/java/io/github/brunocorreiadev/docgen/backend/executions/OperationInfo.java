package io.github.brunocorreiadev.docgen.backend.executions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An operation as the user sees it.
 *
 * @param number order within the task: what an approval names
 * @param stepIndex the step it belongs to; null for a verification after the last one
 * @param summary what the Executor said about it, written by the model
 * @param warnings what DocGen itself noticed
 * @param files what a change set or a deletion does; empty for a command
 * @param command what a command runs and how it ended; null for the other kinds
 * @param correction the step a correction asks for; null for the other kinds
 * @param comment the user's words on a rejection, or why it could not be carried out
 */
public record OperationInfo(
    UUID id,
    UUID executionId,
    UUID taskId,
    int number,
    Integer stepIndex,
    OperationKind kind,
    OperationStatus status,
    String summary,
    List<String> warnings,
    List<FileSummary> files,
    CommandRun command,
    CorrectionInfo correction,
    String comment,
    Instant createdAt,
    Instant decidedAt,
    Instant finishedAt) {

  public OperationInfo {
    warnings = List.copyOf(warnings);
    files = List.copyOf(files);
  }

  /** A file of the operation, without its text. */
  public record FileSummary(ChangeAction action, String path, int added, int removed) {}
}
