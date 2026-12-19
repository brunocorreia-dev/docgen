package io.github.brunocorreiadev.docgen.desktop.app;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyException;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectoryResolver;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.desktop.ai.EngineCheckViewModel;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.MainWindow;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;

/**
 * JavaFX application. Integrates the JavaFX lifecycle with the backend (ADR 0002):
 *
 * <ul>
 *   <li>{@link #init()} runs on the JavaFX launcher thread, not the UI thread: resolves the data
 *       directory, takes the single-instance lock and starts Spring.
 *   <li>{@link #start(Stage)} builds the window, or explains why it cannot.
 *   <li>{@link #stop()} closes the Spring context and releases the lock.
 * </ul>
 *
 * <p>With {@code -Ddocgen.smoke-test=true} the application prints and logs {@value #SMOKE_MARKER}
 * once the window is shown and exits; packaging checks use it to prove the installed app starts.
 */
public final class DocGenFxApplication extends Application {

  public static final String SMOKE_TEST_PROPERTY = "docgen.smoke-test";
  public static final String SMOKE_MARKER = "DOCGEN_SMOKE_OK";

  /** Process exit status when another instance holds the data directory. */
  public static final int EXIT_ALREADY_RUNNING = 2;

  /** Process exit status when startup failed. */
  public static final int EXIT_STARTUP_FAILED = 1;

  /**
   * With {@code -Ddocgen.smoke-test.engine=true} as well, the smoke test also waits for the engine
   * and sends one echo through it before exiting (see {@link EngineSmokeCheck}).
   */
  public static final String SMOKE_TEST_ENGINE_PROPERTY = "docgen.smoke-test.engine";

  /** Process exit status when the engine part of the smoke test failed. */
  public static final int EXIT_SMOKE_ENGINE_FAILED = 3;

  private static final Duration SMOKE_ENGINE_TIMEOUT = Duration.ofSeconds(90);

  private static final Logger log = LoggerFactory.getLogger(DocGenFxApplication.class);

  private static volatile int exitStatus;

  private Messages messages;
  private StartupOutcome outcome;

  @Override
  public void init() {
    messages = Messages.forLocale(Messages.configuredLocale());
    Path dataDirectory = DataDirectoryResolver.forCurrentPlatform().resolve();
    String[] args = getParameters().getRaw().toArray(String[]::new);
    outcome = StartupOutcome.run(DesktopConfiguration.class, dataDirectory, args);
    if (outcome instanceof StartupOutcome.Failed failed) {
      log.error("DocGen failed to start", failed.cause());
    }
    if (outcome instanceof StartupOutcome.Started started
        && System.getProperty(Messages.LOCALE_PROPERTY) == null) {
      // The language chosen in the settings applies from the next start (D-18).
      String language =
          started
              .lifecycle()
              .application()
              .context()
              .getBean(SettingsService.class)
              .get(Settings.UI_LANGUAGE);
      messages = Messages.forLocale(Locale.forLanguageTag(language));
    }
  }

  @Override
  public void start(Stage stage) {
    ThreadGuard.registerUiThreadDetector(Platform::isFxApplicationThread);
    switch (outcome) {
      case StartupOutcome.Started started -> showMainWindow(stage, started);
      case StartupOutcome.AlreadyRunning running ->
          showErrorAndExit(
              EXIT_ALREADY_RUNNING,
              messages.get("startup.already-running.title"),
              messages.format("startup.already-running.body", running.dataDirectory()));
      case StartupOutcome.Failed failed when databaseKeyProblem(failed.cause()) ->
          showErrorAndExit(
              EXIT_STARTUP_FAILED,
              messages.get("startup.database-key.title"),
              messages.get("startup.database-key.body"));
      case StartupOutcome.Failed failed ->
          showErrorAndExit(
              EXIT_STARTUP_FAILED,
              messages.get("startup.failed.title"),
              messages.format(
                  "startup.failed.body", Objects.toString(failed.cause().getMessage(), "")));
    }
  }

  @Override
  public void stop() {
    try {
      if (outcome instanceof StartupOutcome.Started started) {
        started.lifecycle().close();
      }
    } finally {
      ThreadGuard.clearUiThreadDetector();
    }
  }

  private void showMainWindow(Stage stage, StartupOutcome.Started started) {
    ShellViewModel viewModel =
        new ShellViewModel(applicationVersion(), started.lifecycle().dataDirectory().root());
    ApplicationContext context = started.lifecycle().application().context();
    UiTaskRunner runner =
        new UiTaskRunner(context.getBean(BackgroundTaskExecutor.class), Platform::runLater);
    EngineCheckViewModel engineCheck = engineCheck(started);
    MainWindow window =
        new MainWindow(
            viewModel,
            messages,
            DesktopAreas.build(context, viewModel, engineCheck, runner, messages));
    window.show(stage);
    if (Boolean.getBoolean(SMOKE_TEST_PROPERTY)) {
      Platform.runLater(() -> {
        try {
          window.buildAllAreas();
        } catch (RuntimeException e) {
          log.error("An area of the main window failed to build", e);
          exitStatus = EXIT_STARTUP_FAILED;
          Platform.exit();
          return;
        }
        log.info("{}: main window shown", SMOKE_MARKER);
        System.out.println(SMOKE_MARKER);
        if (Boolean.getBoolean(SMOKE_TEST_ENGINE_PROPERTY)) {
          smokeTestEngineThenExit(started);
        } else {
          Platform.exit();
        }
      });
    }
  }

  private void smokeTestEngineThenExit(StartupOutcome.Started started) {
    ApplicationContext context = started.lifecycle().application().context();
    EngineSmokeCheck check =
        new EngineSmokeCheck(
            context.getBean(EngineProcessManager.class),
            context.getBean(EngineDiagnostics.class),
            SMOKE_ENGINE_TIMEOUT);
    Thread.ofPlatform()
        .daemon()
        .name("smoke-engine")
        .start(() -> {
          if (!check.run()) {
            exitStatus = EXIT_SMOKE_ENGINE_FAILED;
          }
          Platform.runLater(Platform::exit);
        });
  }

  private EngineCheckViewModel engineCheck(StartupOutcome.Started started) {
    ApplicationContext context = started.lifecycle().application().context();
    EngineProcessManager engine = context.getBean(EngineProcessManager.class);
    EngineDiagnostics diagnostics = context.getBean(EngineDiagnostics.class);
    UiTaskRunner runner =
        new UiTaskRunner(context.getBean(BackgroundTaskExecutor.class), Platform::runLater);
    EngineCheckViewModel check =
        new EngineCheckViewModel(
            engine.status(), text -> diagnostics.echo(text, token -> {}), runner, messages);
    // Status changes arrive on backend threads; read the current status again on the UI thread
    // so a change between status() above and this registration is not lost.
    engine.addStatusListener(
        changed -> Platform.runLater(() -> check.updateStatus(engine.status())));
    check.updateStatus(engine.status());
    return check;
  }

  /** The database key is unreadable or does not open the database (ADR 0008). */
  private static boolean databaseKeyProblem(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof DatabaseKeyException) {
        return true;
      }
    }
    return false;
  }

  private void showErrorAndExit(int status, String title, String body) {
    exitStatus = status;
    if (Boolean.getBoolean(SMOKE_TEST_PROPERTY)) {
      System.err.println(title + ": " + body);
    } else {
      Alert alert = new Alert(Alert.AlertType.ERROR, body);
      alert.setTitle(title);
      alert.setHeaderText(title);
      alert.showAndWait();
    }
    Platform.exit();
  }

  /** Exit status the launcher reports once JavaFX has shut down; 0 after a normal run. */
  static int exitStatus() {
    return exitStatus;
  }

  static String applicationVersion() {
    String version = DocGenFxApplication.class.getPackage().getImplementationVersion();
    return version == null ? "dev" : version;
  }
}
