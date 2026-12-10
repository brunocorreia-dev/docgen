package io.github.brunocorreiadev.docgen.desktop.app;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectoryResolver;
import io.github.brunocorreiadev.docgen.backend.tasks.ThreadGuard;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.MainWindow;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import java.nio.file.Path;
import java.util.Objects;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    new MainWindow(viewModel, messages).show(stage);
    if (Boolean.getBoolean(SMOKE_TEST_PROPERTY)) {
      Platform.runLater(() -> {
        log.info("{}: main window shown", SMOKE_MARKER);
        System.out.println(SMOKE_MARKER);
        Platform.exit();
      });
    }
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
