package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow.Begun;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException.Problem;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.UncheckedIOException;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Writes an approved change set: all of it or none of it (D-48).
 *
 * <p>Several files cannot be written at once, so this looks at every file before the first write,
 * and puts back what it wrote when a later one fails. It can also be run again after a crash: the
 * hashes say which files already are as approved.
 *
 * <p>Putting back can fail as well, on the same full disk that stopped the write. What is on disk
 * afterwards is therefore checked and not assumed, and what is left is reported by name.
 */
@Component
class ChangeApplier {

  private static final Logger log = LoggerFactory.getLogger(ChangeApplier.class);

  private final AuthorizedWriter writer;

  ChangeApplier(AuthorizedWriter writer) {
    this.writer = writer;
  }

  /** The permissions of a file, or empty when there is none or it is not one DocGen may touch. */
  Optional<Set<PosixFilePermission>> permissions(ProjectInfo project, String path) {
    try {
      return writer.permissions(project.repositoryPath(), path);
    } catch (WriteRefusedException | UncheckedIOException e) {
      return Optional.empty(); // The check before the first write says what is wrong with it.
    }
  }

  /** A file of the change set on disk; the permissions are those a deleted file had. */
  private record Written(FileChange change, Set<PosixFilePermission> permissions) {}

  /**
   * @param begun the change set. When it is resumed, an earlier run may have stopped halfway: files
   *     already as approved are then DocGen's own work, and are put back with the rest on a
   *     conflict
   * @return the files somebody else changed since the change set was prepared; when there is one,
   *     nothing of the change set is left on disk
   * @throws WriteRefusedException when the project does not allow writes
   * @throws UncheckedIOException when a write failed; what had been written was put back
   * @throws RollbackIncompleteException when files could not be put back, whatever the reason to do
   *     it was; beginning it again finishes the write or the undoing
   */
  List<String> apply(ProjectInfo project, UUID taskId, Begun begun) {
    if (!project.repositoryWriteAllowed()) {
      throw new WriteRefusedException(Problem.WRITE_NOT_ALLOWED, project.name());
    }
    List<FileChange> todo = new ArrayList<>();
    List<Written> written = new ArrayList<>();
    List<String> conflicts = new ArrayList<>();
    for (FileChange change : begun.changes()) {
      if (isNow(project, change, change.beforeSha256())) {
        todo.add(change);
      } else if (!isNow(project, change, change.afterSha256())) {
        conflicts.add(change.path());
      } else if (begun.resumed()) {
        written.add(new Written(change, begun.permissions().get(change.path())));
      }
    }
    if (!conflicts.isEmpty()) {
      undo(project, taskId, written, null);
      return conflicts;
    }
    for (FileChange change : todo) {
      try {
        written.add(write(project, taskId, change));
      } catch (WriteRefusedException e) {
        undo(project, taskId, written, e);
        if (e.problem() == Problem.WRITE_NOT_ALLOWED) {
          throw e;
        }
        return List.of(change.path()); // Changed, or replaced by a link, since the check above.
      } catch (RuntimeException e) {
        if (!isNow(project, change, change.beforeSha256())) {
          // It failed after the file had changed.
          written.add(new Written(change, begun.permissions().get(change.path())));
        }
        undo(project, taskId, written, e);
        throw e;
      }
    }
    return List.of();
  }

  private boolean isNow(ProjectInfo project, FileChange change, String sha256) {
    try {
      return Objects.equals(
          writer.currentHash(project.repositoryPath(), change.path()).orElse(null), sha256);
    } catch (WriteRefusedException | UncheckedIOException e) {
      return false; // A link or something unreadable: not the file that was reviewed.
    }
  }

  private Written write(ProjectInfo project, UUID taskId, FileChange change) {
    if (change.action() == ChangeAction.DELETE) {
      return new Written(
          change,
          writer.deleteFromRepository(project, taskId, change.path(), change.beforeSha256(), true));
    }
    writer.writeChange(
        project, taskId, change.path(), change.after(), change.beforeSha256(), null, true);
    return new Written(change, null);
  }

  /**
   * Puts files back, the last one first. One that fails does not stop the others.
   *
   * @throws RollbackIncompleteException when, after trying all, a file is not as it was
   */
  private void undo(
      ProjectInfo project, UUID taskId, List<Written> written, RuntimeException cause) {
    List<String> left = new ArrayList<>();
    for (Written file : written.reversed()) {
      FileChange change = file.change();
      try {
        if (change.action() == ChangeAction.CREATE) {
          writer.deleteFromRepository(project, taskId, change.path(), change.afterSha256(), true);
        } else {
          writer.writeChange(
              project,
              taskId,
              change.path(),
              change.before(),
              change.afterSha256(),
              file.permissions(),
              true);
        }
      } catch (RuntimeException e) {
        log.error("Could not put {} back as it was", change.path(), e);
      }
      if (!isNow(project, change, change.beforeSha256())) {
        left.addFirst(change.path());
      }
    }
    if (!left.isEmpty()) {
      throw new RollbackIncompleteException(left, cause);
    }
  }
}
