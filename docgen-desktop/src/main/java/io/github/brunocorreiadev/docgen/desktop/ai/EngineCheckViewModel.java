package io.github.brunocorreiadev.docgen.desktop.ai;

import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics.EchoOutcome;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * State of the engine check in the AI area: the engine status and the result of the end-to-end echo
 * test (interface → backend → engine → backend → interface).
 *
 * <p>The check uses the engine's test provider, which returns the text it receives; it involves no
 * AI model. All methods except the echo itself run on the UI thread; the echo runs through {@link
 * UiTaskRunner}. Uses JavaFX properties only, so it is testable without the toolkit.
 */
public final class EngineCheckViewModel {

  /** Sends a text through the engine; {@code EngineDiagnostics::echo} in the application. */
  @FunctionalInterface
  public interface EchoService {
    EchoOutcome echo(String text);
  }

  /** What the last check produced. */
  public enum Outcome {
    NONE,
    SUCCESS,
    FAILURE
  }

  private final EchoService echo;
  private final UiTaskRunner runner;
  private final Messages messages;

  private final ObjectProperty<EngineStatus> status = new SimpleObjectProperty<>(this, "status");
  private final StringProperty statusText = new SimpleStringProperty(this, "statusText");
  private final BooleanProperty running = new SimpleBooleanProperty(this, "running");
  private final ObjectProperty<Outcome> outcome =
      new SimpleObjectProperty<>(this, "outcome", Outcome.NONE);
  private final StringProperty resultText = new SimpleStringProperty(this, "resultText", "");
  private final BooleanBinding canCheck;

  public EngineCheckViewModel(
      EngineStatus initialStatus, EchoService echo, UiTaskRunner runner, Messages messages) {
    this.echo = Objects.requireNonNull(echo, "echo");
    this.runner = Objects.requireNonNull(runner, "runner");
    this.messages = Objects.requireNonNull(messages, "messages");
    canCheck =
        Bindings.createBooleanBinding(
            () -> !running.get() && status.get() != null && status.get().available(),
            running,
            status);
    updateStatus(initialStatus);
  }

  /** Records a new engine status. Call on the UI thread. */
  public void updateStatus(EngineStatus newStatus) {
    Objects.requireNonNull(newStatus, "newStatus");
    status.set(newStatus);
    statusText.set(describe(newStatus));
  }

  /**
   * Runs the echo check in the background. Does nothing and returns a completed future when a check
   * is already running or the engine is not available.
   */
  public CompletableFuture<Void> runCheck() {
    if (!canCheck.get()) {
      return CompletableFuture.completedFuture(null);
    }
    running.set(true);
    outcome.set(Outcome.NONE);
    resultText.set(messages.get("ai.engine.check.running"));
    String text = messages.get("ai.engine.check.text");
    return runner.run(() -> echo.echo(text), this::succeeded, this::failed);
  }

  private void succeeded(EchoOutcome result) {
    running.set(false);
    outcome.set(Outcome.SUCCESS);
    resultText.set(messages.format("ai.engine.check.success", result.text(), result.provider()));
  }

  private void failed(Throwable error) {
    running.set(false);
    outcome.set(Outcome.FAILURE);
    resultText.set(
        switch (error) {
          case EngineUnavailableException unavailable ->
              messages.get("ai.engine.check.unavailable");
          case EngineException engine ->
              messages.format("ai.engine.check.failure", engine.code().name());
          default -> messages.format("ai.engine.check.failure", error.getClass().getSimpleName());
        });
  }

  private String describe(EngineStatus engineStatus) {
    String state = messages.get("ai.engine.state." + engineStatus.state().name());
    return engineStatus.engineVersion() == null
        ? messages.format("ai.engine.status", state)
        : messages.format("ai.engine.status.version", state, engineStatus.engineVersion());
  }

  public ReadOnlyObjectProperty<EngineStatus> statusProperty() {
    return status;
  }

  public ReadOnlyStringProperty statusTextProperty() {
    return statusText;
  }

  public ReadOnlyBooleanProperty runningProperty() {
    return running;
  }

  public ReadOnlyObjectProperty<Outcome> outcomeProperty() {
    return outcome;
  }

  public ReadOnlyStringProperty resultTextProperty() {
    return resultText;
  }

  /** True when the engine is available and no check is running. */
  public BooleanBinding canCheckBinding() {
    return canCheck;
  }
}
