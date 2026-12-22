package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.tasks.UnfinishedChanges;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Tells the task service which files DocGen was writing when a task stopped (D-42). */
@Component
class ChangesBeingWritten implements UnfinishedChanges {

  private final ExecutionOperationRepository operations;
  private final ExecutionFileRepository files;

  ChangesBeingWritten(ExecutionOperationRepository operations, ExecutionFileRepository files) {
    this.operations = operations;
    this.files = files;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, String> of(UUID taskId) {
    List<UUID> running =
        operations.findByTaskIdOrderByNumberAsc(taskId).stream()
            .filter(operation -> operation.state() == OperationStatus.RUNNING)
            .map(ExecutionOperation::id)
            .toList();
    Map<String, String> written = new LinkedHashMap<>();
    if (!running.isEmpty()) {
      files.summaries(running).forEach(row -> written.put(row.getPath(), row.getAfterSha256()));
    }
    return written;
  }
}
