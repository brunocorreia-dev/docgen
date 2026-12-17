package io.github.brunocorreiadev.docgen.desktop.settings;

import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot.ModelStats;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.io.File;
import java.nio.file.Path;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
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
      DiagnosticsViewModel diagnostics,
      Messages messages,
      Path dataDirectory,
      KeyProtection keyProtection) {
    Dialogs dialogs = new Dialogs(messages);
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

    VBox diagnosticsSection = diagnosticsSection(diagnostics, dialogs, messages);

    viewModel.load();
    diagnostics.refresh();

    VBox content =
        new VBox(
            10,
            grid,
            Views.note(messages.get("settings.context-window.note")),
            save,
            Views.messageLine(viewModel),
            Views.title(messages.get("settings.data.title")),
            Views.note(messages.format("settings.data", dataDirectory)),
            key,
            Views.note(messages.get("settings.privacy")),
            Views.title(messages.get("diagnostics.title")),
            diagnosticsSection);
    ScrollPane scroll = new ScrollPane(content);
    scroll.setFitToWidth(true);
    VBox.setVgrow(scroll, Priority.ALWAYS);
    return new VBox(scroll);
  }

  private static VBox diagnosticsSection(
      DiagnosticsViewModel diagnostics, Dialogs dialogs, Messages messages) {
    Label summary = new Label();
    summary.setWrapText(true);
    summary.textProperty().bind(diagnostics.summaryProperty());

    TableView<ModelStats> table = new TableView<>(diagnostics.models());
    table.setPrefHeight(160);
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    table.setPlaceholder(new Label(messages.get("diagnostics.models.empty")));

    TableColumn<ModelStats, String> modelCol =
        new TableColumn<>(messages.get("diagnostics.col.model"));
    modelCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().model()));

    TableColumn<ModelStats, String> opsCol = new TableColumn<>(messages.get("diagnostics.col.ops"));
    opsCol.setCellValueFactory(
        cell -> new SimpleStringProperty(Long.toString(cell.getValue().total())));

    TableColumn<ModelStats, String> okCol =
        new TableColumn<>(messages.get("diagnostics.col.success"));
    okCol.setCellValueFactory(cell ->
        new SimpleStringProperty(
            String.format(messages.locale(), "%.0f%%", cell.getValue().successRate())));

    TableColumn<ModelStats, String> retriesCol =
        new TableColumn<>(messages.get("diagnostics.col.retries"));
    retriesCol.setCellValueFactory(cell ->
        new SimpleStringProperty(
            String.format(messages.locale(), "%.2f", cell.getValue().averageRetries())));

    TableColumn<ModelStats, String> ttftCol =
        new TableColumn<>(messages.get("diagnostics.col.ttft"));
    ttftCol.setCellValueFactory(cell ->
        new SimpleStringProperty(
            cell.getValue().medianTtftMs() == null
                ? messages.get("diagnostics.na")
                : cell.getValue().medianTtftMs() + " ms"));

    TableColumn<ModelStats, String> tpsCol = new TableColumn<>(messages.get("diagnostics.col.tps"));
    tpsCol.setCellValueFactory(cell ->
        new SimpleStringProperty(
            cell.getValue().medianTokensPerSecond() == null
                ? messages.get("diagnostics.na")
                : String.format(
                    messages.locale(), "%.1f", cell.getValue().medianTokensPerSecond())));

    table.getColumns().addAll(modelCol, opsCol, okCol, retriesCol, ttftCol, tpsCol);

    TextArea preview = new TextArea();
    preview.setEditable(false);
    preview.setPrefRowCount(8);
    preview.setWrapText(false);
    preview.textProperty().bind(diagnostics.exportPreviewProperty());
    preview.visibleProperty().bind(diagnostics.exportPreviewProperty().isNotEmpty());
    preview.managedProperty().bind(preview.visibleProperty());

    Button refresh = new Button(messages.get("diagnostics.refresh"));
    refresh.disableProperty().bind(diagnostics.busyProperty());
    refresh.setOnAction(event -> diagnostics.refresh());

    Button prepare = new Button(messages.get("diagnostics.preview"));
    prepare.disableProperty().bind(diagnostics.busyProperty());
    prepare.setOnAction(event -> diagnostics.prepareExport());

    Button export = new Button(messages.get("diagnostics.export"));
    export
        .disableProperty()
        .bind(diagnostics.busyProperty().or(diagnostics.exportPreviewProperty().isEmpty()));
    export.setOnAction(event -> {
      DirectoryChooser chooser = new DirectoryChooser();
      chooser.setTitle(messages.get("diagnostics.export"));
      File chosen = chooser.showDialog(export.getScene().getWindow());
      if (chosen == null) {
        return;
      }
      Path directory = chosen.toPath();
      diagnostics.existingExport(
          directory,
          existing -> {
            String body =
                existing.isPresent()
                    ? messages.format(
                        "documents.export.confirm.replace",
                        DiagnosticsViewModel.EXPORT_FILE_NAME,
                        directory)
                    : messages.format(
                        "documents.export.confirm",
                        DiagnosticsViewModel.EXPORT_FILE_NAME,
                        directory);
            diagnostics.export(
                directory,
                existing.orElse(null),
                dialogs.confirm(
                    messages.get("diagnostics.export"), body, messages.get("diagnostics.export")));
          });
    });

    Button clear = new Button(messages.get("diagnostics.clear"));
    clear.disableProperty().bind(diagnostics.busyProperty());
    clear.setOnAction(event ->
        diagnostics.clear(
            dialogs.confirm(
                messages.get("diagnostics.clear"),
                messages.get("diagnostics.clear.confirm"),
                messages.get("diagnostics.clear"))));

    return new VBox(
        8,
        Views.note(messages.get("diagnostics.note")),
        summary,
        table,
        new HBox(8, refresh, prepare, export, clear),
        preview,
        Views.messageLine(diagnostics));
  }
}
