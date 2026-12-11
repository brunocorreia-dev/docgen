package io.github.brunocorreiadev.docgen.desktop.settings;

import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/** The settings area: language, default model and context window (application settings). */
public final class SettingsViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code SettingsService} in the app. */
  public interface Backend {
    String get(SettingDefinition setting);

    void set(SettingDefinition setting, String value);
  }

  public static final List<String> LANGUAGES = List.of("pt-BR", "en");

  private final Backend backend;
  private final StringProperty language = new SimpleStringProperty(this, "language", "pt-BR");
  private final StringProperty model = new SimpleStringProperty(this, "model", "");
  private final StringProperty contextWindow =
      new SimpleStringProperty(this, "contextWindow", "8192");
  private String loadedLanguage = "pt-BR";

  public SettingsViewModel(Backend backend, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
  }

  public CompletableFuture<Void> load() {
    return call(
        () ->
            List.of(
                backend.get(Settings.UI_LANGUAGE),
                backend.get(Settings.AI_MODEL),
                backend.get(Settings.AI_CONTEXT_WINDOW)),
        values -> {
          loadedLanguage = values.get(0);
          language.set(values.get(0));
          model.set(values.get(1));
          contextWindow.set(values.get(2));
        });
  }

  /** Checks every value first; saves nothing if one is refused. */
  public CompletableFuture<Void> save() {
    String newLanguage = language.get();
    String newModel = model.get().strip();
    String newWindow = contextWindow.get().strip();
    if (!Settings.UI_LANGUAGE.isValid(newLanguage)) {
      showInfo(messages.get("settings.invalid.language"));
      return CompletableFuture.completedFuture(null);
    }
    if (!Settings.AI_MODEL.isValid(newModel)) {
      showInfo(messages.get("settings.invalid.model"));
      return CompletableFuture.completedFuture(null);
    }
    if (!Settings.AI_CONTEXT_WINDOW.isValid(newWindow)) {
      showInfo(messages.get("settings.invalid.context-window"));
      return CompletableFuture.completedFuture(null);
    }
    boolean languageChanged = !newLanguage.equals(loadedLanguage);
    return call(
        () -> {
          backend.set(Settings.UI_LANGUAGE, newLanguage);
          backend.set(Settings.AI_MODEL, newModel);
          backend.set(Settings.AI_CONTEXT_WINDOW, newWindow);
          return newLanguage;
        },
        saved -> {
          loadedLanguage = saved;
          showInfo(messages.get(languageChanged ? "settings.saved.restart" : "settings.saved"));
        });
  }

  public StringProperty languageProperty() {
    return language;
  }

  public StringProperty modelProperty() {
    return model;
  }

  public StringProperty contextWindowProperty() {
    return contextWindow;
  }
}
