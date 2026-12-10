package io.github.brunocorreiadev.docgen.backend.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.TestBackendApplication;
import io.github.brunocorreiadev.docgen.backend.logging.LogFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class ApplicationLifecycleTest {

  @TempDir Path temp;

  @Test
  void secondInstanceIsRefusedWhileFirstRunsAndAllowedAfterClose() throws IOException {
    Path data = temp.resolve("data");

    ApplicationLifecycle first =
        ApplicationLifecycle.start(TestBackendApplication.class, data).orElseThrow();
    assertThat(first.application().isRunning()).isTrue();

    assertThat(ApplicationLifecycle.start(TestBackendApplication.class, data)).isEmpty();

    first.close();
    assertThat(first.application().isRunning()).isFalse();

    Optional<ApplicationLifecycle> second =
        ApplicationLifecycle.start(TestBackendApplication.class, data);
    assertThat(second).isPresent();
    second.get().close();
  }

  @Test
  void closeIsIdempotent() throws IOException {
    ApplicationLifecycle lifecycle =
        ApplicationLifecycle.start(TestBackendApplication.class, temp.resolve("data"))
            .orElseThrow();

    lifecycle.close();
    lifecycle.close();

    assertThat(lifecycle.application().isRunning()).isFalse();
  }

  @Test
  void failedStartupReleasesTheLock() throws IOException {
    Path data = temp.resolve("data");

    assertThatThrownBy(() -> ApplicationLifecycle.start(FailingConfiguration.class, data))
        .isInstanceOf(RuntimeException.class);
    assertThat(LogFiles.isOpen(data.resolve("logs").resolve("docgen.log"))).isFalse();

    Optional<ApplicationLifecycle> retry =
        ApplicationLifecycle.start(TestBackendApplication.class, data);
    assertThat(retry).as("lock must be free after a failed start").isPresent();
    retry.get().close();
  }

  @Configuration(proxyBeanMethods = false)
  static class FailingConfiguration {
    @Bean
    Object brokenBean() {
      throw new IllegalStateException("simulated startup failure");
    }
  }
}
