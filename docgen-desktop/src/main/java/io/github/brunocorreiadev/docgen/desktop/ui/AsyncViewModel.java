package io.github.brunocorreiadev.docgen.desktop.ui;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * Base of the area view models: runs backend calls off the UI thread, counts the calls in flight
 * ({@link #busyProperty()}) and shows the last outcome as one line ({@link #messageProperty()}).
 * Uses JavaFX properties only, so it is testable without the toolkit.
 */
public abstract class AsyncViewModel {

  protected final UiTaskRunner runner;
  protected final Messages messages;
  protected final ErrorMessages errors;

  private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
  private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper(this, "message", "");
  private final ReadOnlyBooleanWrapper messageIsError =
      new ReadOnlyBooleanWrapper(this, "messageIsError");
  private int inFlight;

  protected AsyncViewModel(UiTaskRunner runner, Messages messages) {
    this.runner = Objects.requireNonNull(runner, "runner");
    this.messages = Objects.requireNonNull(messages, "messages");
    this.errors = new ErrorMessages(messages);
  }

  /** Runs {@code work} in the background; a failure becomes the message line. */
  protected <T> CompletableFuture<Void> call(Callable<T> work, Consumer<? super T> onSuccess) {
    return call(work, onSuccess, error -> {});
  }

  protected <T> CompletableFuture<Void> call(
      Callable<T> work, Consumer<? super T> onSuccess, Consumer<Throwable> onFailure) {
    inFlight++;
    busy.set(true);
    return runner.run(
        work,
        result -> {
          done();
          onSuccess.accept(result);
        },
        error -> {
          done();
          showError(error);
          onFailure.accept(error);
        });
  }

  private void done() {
    inFlight--;
    busy.set(inFlight > 0);
  }

  protected void showInfo(String text) {
    messageIsError.set(false);
    message.set(text);
  }

  protected void showError(Throwable error) {
    messageIsError.set(!ErrorMessages.isCancellation(error));
    message.set(errors.describe(error));
  }

  protected void clearMessage() {
    messageIsError.set(false);
    message.set("");
  }

  public ReadOnlyBooleanProperty busyProperty() {
    return busy.getReadOnlyProperty();
  }

  public ReadOnlyStringProperty messageProperty() {
    return message.getReadOnlyProperty();
  }

  public ReadOnlyBooleanProperty messageIsErrorProperty() {
    return messageIsError.getReadOnlyProperty();
  }
}
