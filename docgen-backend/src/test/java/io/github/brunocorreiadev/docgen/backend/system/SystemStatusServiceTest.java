package io.github.brunocorreiadev.docgen.backend.system;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.engine.TestEngines;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.VaultConnection;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.backend.system.ComponentStatus.Component;
import io.github.brunocorreiadev.docgen.backend.system.ComponentStatus.State;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus.Overall;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The real Core, with no engine, a stopped engine and the real engine on its fake provider. */
class SystemStatusServiceTest {

  @TempDir Path temp;

  @Test
  void withoutAnEngineTheCoreWorksAndAiIsDisabled() throws Exception {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      SystemStatus status = backend.bean(SystemStatusService.class).status();
      boolean vaultBySystem = backend.bean(KeyProtection.class).bySystem();

      assertThat(status.component(Component.DATABASE).state()).isEqualTo(State.UP);
      // Builds turn the system vault off (docgen.key-vault=none), except where DPAPI is used.
      assertThat(status.component(Component.KEY_VAULT).state())
          .isEqualTo(vaultBySystem ? State.UP : State.DEGRADED);
      assertThat(status.component(Component.ENGINE).state()).isEqualTo(State.DISABLED);
      assertThat(status.component(Component.MODEL_PROVIDER).state()).isEqualTo(State.DISABLED);
      assertThat(status.component(Component.MEMORY))
          .isEqualTo(
              new ComponentStatus(
                  Component.MEMORY,
                  State.DISABLED,
                  "No vault connected; notes are stored in the local database."));
      assertThat(status.overall()).isEqualTo(vaultBySystem ? Overall.UP : Overall.DEGRADED);
      assertThat(status.projects()).isZero();
      assertThat(status.activeTasks()).isZero();
      assertThat(status.components())
          .extracting(ComponentStatus::component)
          .containsExactly(Component.values());
    }
  }

  @Test
  void countsTheRegisteredProjects() throws Exception {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      Path repository = Files.createDirectories(temp.resolve("repo"));
      backend.bean(ProjectService.class).create("repo", repository.toString());

      assertThat(backend.bean(SystemStatusService.class).status().projects()).isEqualTo(1);
    }
  }

  @Test
  void countsTheTasksThatAreNotOver() throws Exception {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      Path repository = Files.createDirectories(temp.resolve("repo"));
      UUID project = backend.bean(ProjectService.class).create("repo", repository.toString()).id();
      TaskService tasks = backend.bean(TaskService.class);
      TaskInfo first = tasks.create(project, "Add a health endpoint");
      tasks.create(project, "Document the API");

      assertThat(backend.bean(SystemStatusService.class).status().activeTasks()).isEqualTo(2);

      tasks.cancel(first.id());
      assertThat(backend.bean(SystemStatusService.class).status().activeTasks()).isEqualTo(1);
    }
  }

  @Test
  void aStoppedEngineIsDownAndOllamaIsNotChecked() throws Exception {
    try (BackendContext backend =
        BackendContext.start(
            temp.resolve("data"),
            "--docgen.engine.command=" + String.join(",", TestEngines.pythonEngine()),
            "--docgen.engine.autostart=false")) {
      SystemStatus status = backend.bean(SystemStatusService.class).status();

      assertThat(status.component(Component.ENGINE).state()).isEqualTo(State.DOWN);
      assertThat(status.component(Component.MODEL_PROVIDER))
          .isEqualTo(
              new ComponentStatus(
                  Component.MODEL_PROVIDER, State.DOWN, "Not checked: the engine is not running."));
      assertThat(status.overall()).isEqualTo(Overall.DEGRADED);
    }
  }

  @Test
  void aRunningEngineAndProviderAreUp() throws Exception {
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      SystemStatus status = backend.bean(SystemStatusService.class).status();

      assertThat(status.component(Component.ENGINE).state()).isEqualTo(State.UP);
      assertThat(status.component(Component.ENGINE).detail()).startsWith("version ");
      assertThat(status.component(Component.MODEL_PROVIDER).state()).isEqualTo(State.UP);
      assertThat(status.component(Component.MODEL_PROVIDER).detail()).isNotBlank();
    }
  }

  @Test
  void aConnectedVaultIsUpAndAnUnreachableOneIsDegraded() throws Exception {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      Path vault = Files.createDirectories(temp.resolve("vault"));
      backend
          .bean(MemoryService.class)
          .connect(new VaultConnection(vault.toString(), List.of(), false));
      SystemStatusService service = backend.bean(SystemStatusService.class);

      assertThat(service.status().component(Component.MEMORY))
          .isEqualTo(new ComponentStatus(Component.MEMORY, State.UP, null));

      // An unplugged disk: the memory still answers from its catalog, so it is not DOWN.
      Files.move(vault, temp.resolve("away"));
      SystemStatus status = service.status();
      assertThat(status.component(Component.MEMORY).state()).isEqualTo(State.DEGRADED);
      assertThat(status.component(Component.MEMORY).detail()).contains("cannot be reached");
      assertThat(status.overall()).isEqualTo(Overall.DEGRADED);
    }
  }

  @Test
  void theCoreIsDownOnlyWhenTheDatabaseOrTheKeyVaultIsDown() {
    ComponentStatus databaseDown = new ComponentStatus(Component.DATABASE, State.DOWN, null);
    ComponentStatus engineDown = new ComponentStatus(Component.ENGINE, State.DOWN, null);
    ComponentStatus engineOff = new ComponentStatus(Component.ENGINE, State.DISABLED, null);
    ComponentStatus vaultWeak = new ComponentStatus(Component.KEY_VAULT, State.DEGRADED, null);
    ComponentStatus databaseUp = new ComponentStatus(Component.DATABASE, State.UP, null);

    assertThat(SystemStatusService.overall(List.of(databaseDown, engineOff)))
        .isEqualTo(Overall.DOWN);
    assertThat(SystemStatusService.overall(List.of(databaseUp, engineDown)))
        .isEqualTo(Overall.DEGRADED);
    assertThat(SystemStatusService.overall(List.of(databaseUp, vaultWeak)))
        .isEqualTo(Overall.DEGRADED);
    assertThat(SystemStatusService.overall(List.of(databaseUp, engineOff))).isEqualTo(Overall.UP);
  }
}
