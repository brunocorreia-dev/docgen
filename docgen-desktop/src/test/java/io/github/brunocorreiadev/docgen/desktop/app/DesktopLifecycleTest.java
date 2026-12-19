package io.github.brunocorreiadev.docgen.desktop.app;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Startup and shutdown of the desktop configuration, without the JavaFX toolkit. */
class DesktopLifecycleTest {

  @TempDir Path temp;

  @Test
  void startsTheBackendWithTheDesktopConfigurationAndStopsIt() {
    StartupOutcome outcome = StartupOutcome.run(DesktopConfiguration.class, temp.resolve("data"));

    assertThat(outcome).isInstanceOf(StartupOutcome.Started.class);
    var lifecycle = ((StartupOutcome.Started) outcome).lifecycle();
    BackgroundTaskExecutor executor =
        lifecycle.application().context().getBean(BackgroundTaskExecutor.class);

    lifecycle.close();

    assertThat(lifecycle.application().isRunning()).isFalse();
    assertThat(executor.isShutdown()).isTrue();
  }

  @Test
  void secondInstanceOnTheSameDataDirectoryIsReportedAsAlreadyRunning() {
    Path data = temp.resolve("data");
    StartupOutcome first = StartupOutcome.run(DesktopConfiguration.class, data);
    try {
      StartupOutcome second = StartupOutcome.run(DesktopConfiguration.class, data);
      assertThat(second).isEqualTo(new StartupOutcome.AlreadyRunning(data));
    } finally {
      ((StartupOutcome.Started) first).lifecycle().close();
    }
  }

  @Test
  void unusableDataDirectoryIsReportedAsFailureInsteadOfThrowing() throws Exception {
    Path file = java.nio.file.Files.createFile(temp.resolve("not-a-directory"));

    StartupOutcome outcome = StartupOutcome.run(DesktopConfiguration.class, file);

    assertThat(outcome).isInstanceOf(StartupOutcome.Failed.class);
  }

  @Test
  void versionFallsBackToDevOutsideAPackagedJar() {
    assertThat(DocGenFxApplication.applicationVersion()).isNotBlank();
  }
}
