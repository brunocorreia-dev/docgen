package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.engine.TestEngines;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import java.io.IOException;
import java.nio.file.Path;

/** The real backend with the real engine running its fake provider, and a model chosen. */
public final class AiTestBackend {

  public static final String MODEL = "fake-model";

  private AiTestBackend() {}

  public static BackendContext start(Path dataDirectory) throws IOException {
    BackendContext backend =
        BackendContext.start(
            dataDirectory,
            "--docgen.engine.command=" + String.join(",", TestEngines.fakeProviderEngine()),
            "--docgen.engine.autostart=false");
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
