package io.github.brunocorreiadev.docgen.backend.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OperationServiceTest {

  @TempDir Path temp;

  private BackendContext backend;
  private OperationService operations;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    operations = backend.bean(OperationService.class);
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void recordsTheLifeCycleWithTimestamps() {
    OperationInfo created =
        operations.create(project, "CODE_ANALYSIS", "llama3.2:3b", "{\"depth\":1}");
    assertThat(created.state()).isEqualTo(OperationState.PENDING);
    assertThat(created.startedAt()).isNull();

    OperationInfo running = operations.start(created.id());
    OperationInfo done = operations.succeed(created.id());

    assertThat(running.startedAt()).isNotNull();
    assertThat(done.state()).isEqualTo(OperationState.SUCCEEDED);
    assertThat(done.finishedAt()).isAfterOrEqualTo(done.startedAt());
    assertThat(done.parameters()).isEqualTo("{\"depth\":1}");
    assertThat(operations.history(project)).containsExactly(done);
  }

  @Test
  void recentListsOperationsOfEveryProjectAndOutsideProjects() {
    OperationInfo first = operations.create(project, "CODE_ANALYSIS", null, null);
    OperationInfo second = operations.create(null, "MODEL_PULL", "llama3.2:3b", null);

    assertThat(operations.recent())
        .extracting(OperationInfo::id)
        .containsExactlyInAnyOrder(first.id(), second.id());
  }

  @Test
  void refusesTransitionsTheLifeCycleDoesNotAllow() {
    UUID id = operations.create(project, "CODE_ANALYSIS", null, null).id();

    assertThatThrownBy(() -> operations.succeed(id))
        .isInstanceOf(IllegalOperationTransitionException.class);
    operations.cancel(id);
    assertThatThrownBy(() -> operations.start(id))
        .isInstanceOf(IllegalOperationTransitionException.class);
    assertThat(operations.get(id).state()).isEqualTo(OperationState.CANCELLED);
  }

  @Test
  void failureKeepsTheCodeAndATruncatedMessage() {
    UUID id = operations.create(null, "MODEL_DOWNLOAD", null, null).id();
    operations.start(id);

    OperationInfo failed = operations.fail(id, "ENGINE_UNAVAILABLE", "x".repeat(5000));

    assertThat(failed.state()).isEqualTo(OperationState.FAILED);
    assertThat(failed.errorCode()).isEqualTo("ENGINE_UNAVAILABLE");
    assertThat(failed.errorMessage()).hasSize(OperationService.MAX_ERROR_MESSAGE_LENGTH);
  }

  @Test
  void refusesInvalidInput() {
    assertThatThrownBy(() -> operations.create(project, "code analysis", null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> operations.create(UUID.randomUUID(), "CODE_ANALYSIS", null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            operations.create(
                project,
                "CODE_ANALYSIS",
                null,
                "x".repeat(OperationService.MAX_PARAMETERS_LENGTH + 1)))
        .isInstanceOf(IllegalArgumentException.class);
    UUID id = operations.create(project, "CODE_ANALYSIS", null, null).id();
    assertThatThrownBy(() -> operations.fail(id, "bad code", "x"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void unfinishedOperationsFailWhenTheApplicationStartsAgain() throws IOException {
    UUID pending = operations.create(project, "CODE_ANALYSIS", null, null).id();
    UUID running = operations.create(project, "CODE_ANALYSIS", null, null).id();
    operations.start(running);
    UUID done = operations.create(project, "CODE_ANALYSIS", null, null).id();
    operations.start(done);
    operations.succeed(done);
    backend.close();

    backend = BackendContext.start(temp.resolve("data"));
    operations = backend.bean(OperationService.class);

    for (UUID id : new UUID[] {pending, running}) {
      OperationInfo info = operations.get(id);
      assertThat(info.state()).isEqualTo(OperationState.FAILED);
      assertThat(info.errorCode()).isEqualTo(OperationService.INTERRUPTED);
      assertThat(info.finishedAt()).isNotNull();
    }
    assertThat(operations.get(done).state()).isEqualTo(OperationState.SUCCEEDED);
  }
}
