package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.engine.TestEngines;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The real backend with the real engine running its fake provider, and a model chosen. */
public final class AiTestBackend {

  public static final String MODEL = "fake-model";

  private AiTestBackend() {}

  public static BackendContext start(Path dataDirectory, String... args) throws IOException {
    List<String> all = new ArrayList<>(List.of(args));
    all.add("--docgen.engine.command=" + String.join(",", TestEngines.fakeProviderEngine()));
    all.add("--docgen.engine.autostart=false");
    BackendContext backend = BackendContext.start(dataDirectory, all.toArray(String[]::new));
    try {
      if (backend.bean(EngineProcessManager.class).start().state() != State.AVAILABLE) {
        throw new IllegalStateException("engine did not start");
      }
      backend.bean(SettingsService.class).set(Settings.AI_MODEL, MODEL);
      return backend;
    } catch (RuntimeException e) {
      backend.close();
      throw e;
    }
  }
}
