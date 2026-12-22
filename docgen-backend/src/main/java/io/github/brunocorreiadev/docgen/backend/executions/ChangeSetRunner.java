package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Carries out an approved change set or deletion. The record that it began is committed before the
 * first write and the record of its end after the last one, so a crash in between is seen by the
 * next run, which finishes the work or undoes it.
 */
@Component
public class ChangeSetRunner {

  private final ExecutionWorkflow workflow;
  private final ChangeApplier applier;

  ChangeSetRunner(ExecutionWorkflow workflow, ChangeApplier applier) {
    this.workflow = workflow;
    this.applier = applier;
  }

  /**
   * Writes the files, or none of them when one changed since the user saw the diff: the step is
   * then proposed again.
   *
   * @throws io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException when the project
   *     no longer allows writes; this run wrote nothing, and a resume tries again
   * @throws java.io.UncheckedIOException when the disk refused a write; what was written was put
   *     back, and a resume tries again
   * @throws RollbackIncompleteException when some files could not be put back; the operation names
   *     them, and a resume finishes the write or the undoing
   */
  public void run(ProjectInfo project, UUID taskId, int number) {
    ExecutionWorkflow.Begun begun =
        workflow.begin(taskId, number, path -> applier.permissions(project, path));
    List<String> conflicts;
    try {
      conflicts = applier.apply(project, taskId, begun);
    } catch (RollbackIncompleteException e) {
      workflow.failed(taskId, number, e.files());
      throw e;
    } catch (RuntimeException e) {
      workflow.failed(taskId, number, List.of());
      throw e;
    }
    if (conflicts.isEmpty()) {
      workflow.applied(taskId, number);
    } else {
      workflow.outdated(taskId, number, conflicts, begun.resumed());
    }
  }
}
