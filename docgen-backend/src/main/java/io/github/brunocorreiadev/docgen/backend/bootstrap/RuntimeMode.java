package io.github.brunocorreiadev.docgen.backend.bootstrap;

import java.util.Map;
import org.springframework.boot.WebApplicationType;

/**
 * Which interface drives this Core instance (ADR 0011, ADR 0013).
 *
 * <p>The business rules are the same in every mode; only process-level behaviour changes: whether
 * AWT may open windows, whether logs also go to the console, whether the Python engine starts on
 * its own and whether a web server runs.
 *
 * <p>Only {@link #SERVER} runs a web server. The web application type is pinned by {@link
 * DocGenBootstrap} above every other property source, so a CLI command or the desktop never opens a
 * port, even with Spring Web on the class path (docgen-cli carries docgen-api for {@code docgen
 * serve}) and even if the environment sets {@code spring.main.web-application-type}.
 */
public enum RuntimeMode {

  /** The JavaFX desktop application (frozen, ADR 0011): windows allowed, engine starts eagerly. */
  DESKTOP(false, WebApplicationType.NONE, Map.of()),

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
      WebApplicationType.NONE,
      Map.of(
          "logging.threshold.console", "OFF",
          "docgen.engine.autostart", "false",
          "spring.main.register-shutdown-hook", "false",
          "logging.register-shutdown-hook", "false")),

  /**
   * The local API ({@code docgen serve}, ADR 0012, ADR 0013): Spring Web MVC on embedded Tomcat.
   *
   * <p>Like {@link #CLI}, the process belongs to the {@code docgen serve} command: the console
   * shows the command's own lines, the command closes the Core on Ctrl+C and the engine starts on
   * demand. The server listens on {@code 127.0.0.1} by default (ADR 0012); the request filter of
   * docgen-api also rejects any {@code Host} that is not a loopback name (D-31). Requests run on
   * virtual threads, which keeps long SSE connections cheap. Error pages carry no stack trace or
   * message: the API answers with its own Problem Details.
   */
  SERVER(
      true,
      WebApplicationType.SERVLET,
      Map.ofEntries(
          Map.entry("logging.threshold.console", "OFF"),
          Map.entry("docgen.engine.autostart", "false"),
          Map.entry("spring.main.register-shutdown-hook", "false"),
          Map.entry("logging.register-shutdown-hook", "false"),
          Map.entry("server.address", "127.0.0.1"),
          Map.entry("server.port", String.valueOf(RuntimeMode.DEFAULT_PORT)),
          Map.entry("spring.threads.virtual.enabled", "true"),
          Map.entry("server.error.whitelabel.enabled", "false"),
          Map.entry("server.error.include-stacktrace", "never"),
          Map.entry("server.error.include-message", "never"),
          Map.entry("spring.servlet.multipart.enabled", "false")));

  /** Spring property with the mode name, for beans that must behave differently per mode. */
  public static final String PROPERTY = "docgen.runtime-mode";

  /**
   * Port of the local API when none is given; the same as the contract's {@code port} server
   * variable (docs/api/openapi.yaml). Clients never assume it: they read the discovery file.
   */
  public static final int DEFAULT_PORT = 7311;

  private final boolean headless;
  private final WebApplicationType webApplicationType;
  private final Map<String, Object> properties;

  RuntimeMode(
      boolean headless, WebApplicationType webApplicationType, Map<String, Object> properties) {
    this.headless = headless;
    this.webApplicationType = webApplicationType;
    this.properties = properties;
  }

  /** Whether {@code java.awt.headless} is set: no window can be opened in this mode. */
  public boolean headless() {
    return headless;
  }

  /** Whether this mode runs a web server; only {@link #SERVER} does. */
  public WebApplicationType webApplicationType() {
    return webApplicationType;
  }

  /** Spring properties this mode adds on top of the defaults of {@link DocGenBootstrap}. */
  Map<String, Object> properties() {
    return properties;
  }
}
