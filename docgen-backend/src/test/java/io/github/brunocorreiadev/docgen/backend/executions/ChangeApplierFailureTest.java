package io.github.brunocorreiadev.docgen.backend.executions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    assertThatThrownBy(
            () -> new ChangeApplier(writer).apply(project, task, List.of(first, second), false))
        .isInstanceOf(UncheckedIOException.class);

    verify(writer).writeChange(project, task, "a", "new", "1", null, true);
    verify(writer).writeChange(project, task, "a", "old", "2", null, true);
    assertThat(first.before()).isEqualTo("old");
  }
}
