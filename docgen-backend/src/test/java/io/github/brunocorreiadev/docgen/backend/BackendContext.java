package io.github.brunocorreiadev.docgen.backend;

import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import java.io.IOException;
import java.nio.file.Path;

/** Starts the real backend (H2 file database included) on a data directory, for tests. */
public final class BackendContext implements AutoCloseable {

  private final ApplicationLifecycle lifecycle;

  private BackendContext(ApplicationLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  public static BackendContext start(Path dataDirectory, String... args) throws IOException {
    return new BackendContext(
        ApplicationLifecycle.start(TestBackendApplication.class, dataDirectory, args)
            .orElseThrow(() -> new IllegalStateException("data directory already in use")));
  }

  public <T> T bean(Class<T> type) {
    return lifecycle.application().context().getBean(type);
  }

  @Override
  public void close() {
    lifecycle.close();
  }
}
