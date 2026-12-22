package io.github.brunocorreiadev.docgen.backend;

import io.github.brunocorreiadev.docgen.backend.bootstrap.ApplicationLifecycle;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Starts the real backend (H2 file database included) on a data directory, for tests. */
public final class BackendContext implements AutoCloseable {

  /** The switch of the Orchestrator, to be followed by true or false. */
  public static final String AGENTS = "--docgen.agents.autostart=";

  private final ApplicationLifecycle lifecycle;

  private BackendContext(ApplicationLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  /**
   * Starts the backend. The agents stay off unless {@code args} turns them on: most tests move a
   * task by hand, and an Orchestrator that took it first would change it under them.
   */
  public static BackendContext start(Path dataDirectory, String... args) throws IOException {
    List<String> all = new ArrayList<>(List.of(args));
    if (all.stream().noneMatch(arg -> arg.startsWith(AGENTS))) {
      all.add(AGENTS + "false");
    }
    return new BackendContext(
        ApplicationLifecycle.start(
                TestBackendApplication.class, dataDirectory, all.toArray(String[]::new))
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
