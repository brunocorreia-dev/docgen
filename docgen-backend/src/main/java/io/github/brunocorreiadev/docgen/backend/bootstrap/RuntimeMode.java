package io.github.brunocorreiadev.docgen.backend.bootstrap;

import java.util.Map;

/**
 * Which interface drives this Core instance (ADR 0011, ADR 0013).
 *
 * <p>The business rules are the same in every mode; only process-level behaviour changes: whether
 * AWT may open windows, whether logs also go to the console and whether the Python engine starts on
 * its own. The server mode used by the local API joins this list in phase B4.
 */
public enum RuntimeMode {

  /** The JavaFX desktop application (frozen, ADR 0011): windows allowed, engine starts eagerly. */
  DESKTOP(false, Map.of()),

  /**
   * One CLI command run in process. Standard output belongs to the command, so the console log is
   * switched off (the log file keeps everything). The engine is a separate Python process that
   * takes seconds to start; commands that need it start it on demand, so {@code docgen project
   * list} stays fast.
   *
   * <p>Spring's shutdown hooks are off: on Ctrl+C the CLI first cancels the running operation, lets
   * the command report it and only then closes the Core. Spring's own hook would close the context
   * at the same moment, under the command's feet, and stop the logging before the cancellation is
   * written to the log file.
   */
  CLI(
      true,
      Map.of(
          "logging.threshold.console", "OFF",
          "docgen.engine.autostart", "false",
          "spring.main.register-shutdown-hook", "false",
          "logging.register-shutdown-hook", "false"));

  /** Spring property with the mode name, for beans that must behave differently per mode. */
  public static final String PROPERTY = "docgen.runtime-mode";

  private final boolean headless;
  private final Map<String, Object> properties;

  RuntimeMode(boolean headless, Map<String, Object> properties) {
    this.headless = headless;
    this.properties = properties;
  }

  /** Whether {@code java.awt.headless} is set: no window can be opened in this mode. */
  public boolean headless() {
    return headless;
  }

  /** Spring properties this mode adds on top of the defaults of {@link DocGenBootstrap}. */
  Map<String, Object> properties() {
    return properties;
  }
}
