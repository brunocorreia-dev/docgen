package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics.EchoOutcome;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The end-to-end path inside the backend, and the application without an engine. */
class EngineDiagnosticsTest {

  @TempDir Path temp;

  private static String commandProperty(List<String> command) {
    return "--docgen.engine.command=" + String.join(",", command);
  }

  @Test
  void echoGoesThroughAPersistedOperationAndTheEngine() throws IOException {
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            commandProperty(TestEngines.pythonEngine()),
            "--docgen.engine.autostart=false")) {
      assertThat(backend.bean(EngineProcessManager.class).start().state())
          .isEqualTo(State.AVAILABLE);
      List<String> tokens = new ArrayList<>();

      EchoOutcome outcome = backend.bean(EngineDiagnostics.class).echo("hello engine", tokens::add);

      assertThat(outcome.text()).isEqualTo("hello engine");
      assertThat(outcome.provider()).isEqualTo("fake");
      assertThat(String.join("", tokens)).isEqualTo("hello engine");
      OperationInfo operation = backend.bean(OperationService.class).get(outcome.operationId());
      assertThat(operation.type()).isEqualTo(EngineDiagnostics.OPERATION_TYPE);
      assertThat(operation.state()).isEqualTo(OperationState.SUCCEEDED);
    }
  }

  @Test
  void withTheEngineDownProjectsStillWorkAndAiCallsFailCleanly() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo"));
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            "--docgen.engine.command=" + temp.resolve("missing-engine"),
            "--docgen.engine.autostart=false")) {
      EngineProcessManager engine = backend.bean(EngineProcessManager.class);
      assertThat(engine.start().state()).isEqualTo(State.FAILED);

      ProjectService projects = backend.bean(ProjectService.class);
      ProjectInfo project = projects.create("Without engine", repository.toString());
      assertThat(projects.list()).extracting(ProjectInfo::id).containsExactly(project.id());

      EngineDiagnostics diagnostics = backend.bean(EngineDiagnostics.class);
      assertThatThrownBy(() -> diagnostics.echo("hello", token -> {}))
          .isInstanceOf(EngineUnavailableException.class);
      List<OperationInfo> history = backend.bean(OperationService.class).history(null);
      assertThat(history)
          .singleElement()
          .satisfies(operation -> {
            assertThat(operation.state()).isEqualTo(OperationState.FAILED);
            assertThat(operation.errorCode()).isEqualTo("ENGINE_UNAVAILABLE");
          });
    }
  }

  @Test
  void withoutAnyEngineConfiguredTheApplicationStarts() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      assertThat(backend.bean(EngineProcessManager.class).status().state())
          .isEqualTo(State.NOT_CONFIGURED);
      assertThat(backend.bean(ProjectService.class).list()).isEmpty();
    }
  }
}
