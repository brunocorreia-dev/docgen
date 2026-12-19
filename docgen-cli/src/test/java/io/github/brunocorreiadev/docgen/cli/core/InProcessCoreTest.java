package io.github.brunocorreiadev.docgen.cli.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The real Core in CLI mode: encrypted database, Flyway, instance lock. No mocks. */
class InProcessCoreTest {

  @TempDir Path dataDirectory;

  @Test
  void opensTheCoreInCliModeWithoutStartingTheEngine() {
    try (InProcessCore core = InProcessCore.open(dataDirectory)) {
      assertThat(core.service(ProjectService.class).list()).isEmpty();
      assertThat(core.dataDirectory().root()).isEqualTo(dataDirectory.toAbsolutePath().normalize());
      // The engine starts on demand in the CLI (RuntimeMode.CLI), never on its own.
      assertThat(core.service(EngineProcessManager.class).status().state())
          .isNotIn(EngineStatus.State.STARTING, EngineStatus.State.AVAILABLE);
    }
  }

  @Test
  void aSecondProcessOnTheSameDataDirectoryIsRefusedAsBusy() {
    try (InProcessCore first = InProcessCore.open(dataDirectory)) {
      assertThatThrownBy(() -> InProcessCore.open(dataDirectory))
          .isInstanceOfSatisfying(
              CliException.class,
              e -> {
                assertThat(e.exitCode()).isEqualTo(ExitCodes.CONFLICT);
                assertThat(e.code()).isEqualTo("INSTANCE_BUSY");
              });
    }
    // Closing released the lock.
    try (InProcessCore again = InProcessCore.open(dataDirectory)) {
      assertThat(again.service(ProjectService.class).list()).isEmpty();
    }
  }

  @Test
  void anUnusableDataDirectoryIsReportedAsUnavailable() throws Exception {
    Path file = Files.writeString(dataDirectory.resolve("not-a-directory"), "x");

    assertThatThrownBy(() -> InProcessCore.open(file))
        .isInstanceOfSatisfying(
            CliException.class, e -> assertThat(e.exitCode()).isEqualTo(ExitCodes.UNAVAILABLE));
  }
}
