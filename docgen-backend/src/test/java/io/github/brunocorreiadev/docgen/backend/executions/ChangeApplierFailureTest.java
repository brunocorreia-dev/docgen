package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow.Begun;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A disk that fails in the middle, which a real one does not do on demand (nor for root). */
class ChangeApplierFailureTest {

  @Test
  void whatWasWrittenBeforeTheFailureIsPutBack() {
    AuthorizedWriter writer = mock(AuthorizedWriter.class);
    ProjectInfo project =
        new ProjectInfo(
            UUID.randomUUID(), "p", Path.of("repo"), true, Instant.EPOCH, Instant.EPOCH);
    UUID task = UUID.randomUUID();
    FileChange first = new FileChange(ChangeAction.MODIFY, "a", "old", "1", "new", "2");
    FileChange second = new FileChange(ChangeAction.MODIFY, "b", "old", "3", "new", "4");
    when(writer.currentHash(any(), eq("a"))).thenReturn(Optional.of("1"));
    when(writer.currentHash(any(), eq("b"))).thenReturn(Optional.of("3"));
    when(writer.writeChange(any(), any(), eq("b"), any(), any(), any(), anyBoolean()))
        .thenThrow(new UncheckedIOException(new IOException("No space left on device")));

    assertThatThrownBy(() ->
            new ChangeApplier(writer)
                .apply(project, task, new Begun(List.of(first, second), Map.of(), false)))
        .isInstanceOf(UncheckedIOException.class);

    verify(writer).writeChange(project, task, "a", "new", "1", null, true);
    verify(writer).writeChange(project, task, "a", "old", "2", null, true);
    assertThat(first.before()).isEqualTo("old");
  }

  /** One file that cannot be restored must not keep the others from being restored. */
  @Test
  void whatCannotBePutBackIsNamedAndTheRestIsPutBackAllTheSame() {
    Map<String, String> disk = new HashMap<>(Map.of("a", "old", "b", "old", "c", "old"));
    AuthorizedWriter writer = writerOn(disk, Set.of("c>new", "b>old"));

    assertThatThrownBy(() -> apply(writer, List.of("a", "b", "c"), false))
        .isInstanceOfSatisfying(
            RollbackIncompleteException.class,
            e -> {
              assertThat(e.files()).containsExactly("b");
              assertThat(e).hasMessageContaining("could not be put back: b");
              assertThat(e).hasCauseInstanceOf(UncheckedIOException.class);
            });

    assertThat(disk).containsEntry("a", "old").containsEntry("b", "new").containsEntry("c", "old");
  }

  @Test
  void aConflictAfterACrashIsNotReportedAsACleanOneWhenTheUndoFails() {
    Map<String, String> disk = new HashMap<>(Map.of("a", "new", "b", "mine"));
    AuthorizedWriter writer = writerOn(disk, Set.of("a>old"));

    assertThatThrownBy(() -> apply(writer, List.of("a", "b"), true))
        .isInstanceOfSatisfying(
            RollbackIncompleteException.class, e -> assertThat(e.files()).containsExactly("a"));
    assertThat(disk).containsEntry("b", "mine");
  }

  /** What counts is the disk: a write can fail after the file has changed. */
  @Test
  void aFileThatChangedBeforeItsWriteFailedIsPutBackToo() {
    Map<String, String> disk = new HashMap<>(Map.of("a", "old"));
    AuthorizedWriter writer = writerOn(disk, Set.of("a>new after the write"));

    assertThatThrownBy(() -> apply(writer, List.of("a"), false))
        .isInstanceOf(UncheckedIOException.class);

    assertThat(disk).containsEntry("a", "old");
  }

  /**
   * A writer on a disk kept in a map, where the text of a file is its own hash.
   *
   * @param failures the writes that fail, as {@code path>text}
   */
  private static AuthorizedWriter writerOn(Map<String, String> disk, Set<String> failures) {
    AuthorizedWriter writer = mock(AuthorizedWriter.class);
    when(writer.currentHash(any(), any()))
        .thenAnswer(call -> Optional.ofNullable(disk.get(call.<String>getArgument(1))));
    when(writer.writeChange(any(), any(), any(), any(), any(), any(), anyBoolean()))
        .thenAnswer(call -> {
          String write = call.getArgument(2) + ">" + call.getArgument(3);
          boolean after = failures.contains(write + " after the write");
          if (!failures.contains(write)) {
            disk.put(call.getArgument(2), call.getArgument(3));
          }
          if (after || failures.contains(write)) {
            throw new UncheckedIOException(new IOException("No space left on device"));
          }
          return null;
        });
    return writer;
  }

  private static void apply(AuthorizedWriter writer, List<String> paths, boolean resumed) {
    ProjectInfo project =
        new ProjectInfo(
            UUID.randomUUID(), "p", Path.of("repo"), true, Instant.EPOCH, Instant.EPOCH);
    List<FileChange> changes =
        paths.stream()
            .map(path -> new FileChange(ChangeAction.MODIFY, path, "old", "old", "new", "new"))
            .toList();
    new ChangeApplier(writer)
        .apply(project, UUID.randomUUID(), new Begun(changes, Map.of(), resumed));
  }
}
