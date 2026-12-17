package io.github.brunocorreiadev.docgen.desktop.settings;

import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.nio.file.Path;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** The settings area. Project file rules live in the projects area, next to the project. */
public final class SettingsView {

  private SettingsView() {}

  /**
   * @param keyProtection how the database key is protected; shown under the data directory, as a
   *     warning when only the permissions of its file protect it (ADR 0009)
   */
  public static VBox build(
      SettingsViewModel viewModel,
      Messages messages,
      Path dataDirectory,
      KeyProtection keyProtection) {
    ChoiceBox<String> language = new ChoiceBox<>();
    language.getItems().setAll(SettingsViewModel.LANGUAGES);
    language.setConverter(
        new StringConverter<>() {
          @Override
          public String toString(String tag) {
            return tag == null ? "" : messages.get("settings.language." + tag);
          }

          @Override
          public String fromString(String text) {
            return null;
          }
        });
    language.valueProperty().bindBidirectional(viewModel.languageProperty());
    TextField model = new TextField();
    model.setPromptText(messages.get("settings.model.prompt"));
    model.textProperty().bindBidirectional(viewModel.modelProperty());
    TextField window = new TextField();
    window.textProperty().bindBidirectional(viewModel.contextWindowProperty());
    Button save = new Button(messages.get("settings.save"));
    save.disableProperty().bind(viewModel.busyProperty());
    save.setOnAction(event -> viewModel.save());

    GridPane grid = new GridPane();
    grid.setHgap(10);
    grid.setVgap(8);
    grid.addRow(0, new Label(messages.get("settings.language")), language);
    grid.addRow(1, new Label(messages.get("settings.model")), model);
    grid.addRow(2, new Label(messages.get("settings.context-window")), window);
    Label key = Views.note(messages.get("settings.key." + keyProtection.id()));
    if (!keyProtection.bySystem()) {
      key.getStyleClass().add("result-failure");
    }
    viewModel.load();
    return new VBox(
        10,
        grid,
        Views.note(messages.get("settings.context-window.note")),
        save,
        Views.messageLine(viewModel),
        Views.title(messages.get("settings.data.title")),
        Views.note(messages.format("settings.data", dataDirectory)),
        key,
        Views.note(messages.get("settings.privacy")));
  }
}
