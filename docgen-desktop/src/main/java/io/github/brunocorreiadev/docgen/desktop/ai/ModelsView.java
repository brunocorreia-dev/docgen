package io.github.brunocorreiadev.docgen.desktop.ai;

import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.ai.QueuedOperation;
import io.github.brunocorreiadev.docgen.desktop.ai.ModelsViewModel.ModelRow;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The AI area: Ollama, this machine, models, the inference test, the queue and the engine check.
 */
public final class ModelsView {

  private ModelsView() {}

  public static ScrollPane build(
      ModelsViewModel viewModel, EngineCheckViewModel engineCheck, Messages messages) {
    Dialogs dialogs = new Dialogs(messages);

    // Ollama and this machine
    Label ollama = new Label();
    ollama.textProperty().bind(viewModel.ollamaTextProperty());
    Button refresh = new Button(messages.get("ai.refresh"));
    refresh.disableProperty().bind(viewModel.busyProperty());
    refresh.setOnAction(event -> viewModel.refresh());
    Label install = Views.note(messages.get("ai.ollama.install"));
    install
        .visibleProperty()
        .bind(
            Bindings.createBooleanBinding(
                () ->
                    viewModel.ollamaProperty().get() != null
                        && viewModel.ollamaProperty().get().state()
                            == OllamaStatus.State.UNAVAILABLE,
                viewModel.ollamaProperty()));
    install.managedProperty().bind(install.visibleProperty());
    Label hardware = new Label();
    hardware.setWrapText(true);
    hardware.textProperty().bind(viewModel.hardwareTextProperty());

    // Installed models
    ListView<ModelRow> models = new ListView<>(viewModel.models());
    models.setPrefHeight(170);
    models.setPlaceholder(new Label(messages.get("ai.models.empty")));
    models.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(ModelRow item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
              setText(null);
              return;
            }
            String name = item.model().name();
            boolean isDefault = name.equals(viewModel.defaultModelProperty().get());
            setText(
                messages.format(
                    isDefault ? "ai.models.row.default" : "ai.models.row",
                    name,
                    Formats.bytes(item.model().sizeBytes(), messages.locale()),
                    messages.get("ai.fit.short." + item.fit().name())));
          }
        });
    viewModel.defaultModelProperty().addListener((obs, old, now) -> models.refresh());
    models
        .getSelectionModel()
        .selectedItemProperty()
        .addListener((obs, old, now) -> viewModel.showDetails(now));
    var noSelection = models.getSelectionModel().selectedItemProperty().isNull();

    Button useDefault = new Button(messages.get("ai.model.default"));
    useDefault.disableProperty().bind(noSelection);
    useDefault.setOnAction(
        event -> viewModel.useAsDefault(models.getSelectionModel().getSelectedItem()));
    Button test = new Button(messages.get("ai.test"));
    test.disableProperty().bind(noSelection.or(viewModel.testOperationProperty().isNotNull()));
    test.setOnAction(
        event -> viewModel.inferenceTest(models.getSelectionModel().getSelectedItem()));
    Button cancelTest = new Button(messages.get("ai.cancel"));
    cancelTest.disableProperty().bind(viewModel.testOperationProperty().isNull());
    cancelTest.setOnAction(event -> viewModel.cancelTest());
    Button remove = new Button(messages.get("ai.model.remove"));
    remove.disableProperty().bind(noSelection);
    remove.setOnAction(event -> {
      ModelRow row = models.getSelectionModel().getSelectedItem();
      boolean confirmed =
          row != null
              && dialogs.confirm(
                  messages.get("ai.model.remove"),
                  messages.format("ai.model.remove.confirm", row.model().name()),
                  messages.get("ai.model.remove"));
      viewModel.delete(row, confirmed);
    });
    Label details = new Label();
    details.setWrapText(true);
    details.textProperty().bind(viewModel.detailsTextProperty());
    TextArea testOutput = new TextArea();
    testOutput.setEditable(false);
    testOutput.setWrapText(true);
    testOutput.setPrefRowCount(3);
    testOutput.textProperty().bind(viewModel.testOutputProperty());
    Label metrics = new Label();
    metrics.textProperty().bind(viewModel.testMetricsProperty());

    // Download
    TextField pullName = new TextField();
    pullName.setPromptText(messages.get("ai.pull.prompt"));
    pullName.textProperty().bindBidirectional(viewModel.pullNameProperty());
    HBox.setHgrow(pullName, Priority.ALWAYS);
    Button pull = new Button(messages.get("ai.pull"));
    pull.disableProperty()
        .bind(viewModel.pullOperationProperty().isNotNull().or(pullName.textProperty().isEmpty()));
    pull.setOnAction(event -> {
      String name = pullName.getText().strip();
      boolean confirmed =
          dialogs.confirm(
              messages.get("ai.pull"),
              messages.format(
                  "ai.pull.confirm", name, viewModel.freeDiskText(), viewModel.pullOriginText()),
              messages.get("ai.pull"));
      viewModel.pull(confirmed);
    });
    Button cancelPull = new Button(messages.get("ai.cancel"));
    cancelPull.disableProperty().bind(viewModel.pullOperationProperty().isNull());
    cancelPull.setOnAction(event -> viewModel.cancelPull());
    ProgressBar progress = new ProgressBar();
    progress.setMaxWidth(Double.MAX_VALUE);
    progress.progressProperty().bind(viewModel.pullProgressProperty());
    progress.visibleProperty().bind(viewModel.pullOperationProperty().isNotNull());
    Label pullText = new Label();
    pullText.textProperty().bind(viewModel.pullTextProperty());

    // Queue
    ListView<QueuedOperation> queue = new ListView<>(viewModel.queue());
    queue.setPrefHeight(110);
    queue.setPlaceholder(new Label(messages.get("ai.queue.empty")));
    queue.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(QueuedOperation item, boolean empty) {
            super.updateItem(item, empty);
            setText(
                empty || item == null
                    ? null
                    : messages.format(
                        item.running() ? "ai.queue.running" : "ai.queue.waiting",
                        messages.get("operation.type." + item.type()),
                        item.model() == null ? "" : item.model(),
                        messages.get("ai.lane." + item.lane().name())));
          }
        });
    Button cancelQueued = new Button(messages.get("ai.cancel"));
    cancelQueued.disableProperty().bind(queue.getSelectionModel().selectedItemProperty().isNull());
    cancelQueued.setOnAction(event -> {
      QueuedOperation item = queue.getSelectionModel().getSelectedItem();
      if (item != null) {
        viewModel.cancel(item.operationId());
      }
    });

    VBox content =
        new VBox(
            10,
            Views.title(messages.get("ai.ollama.title")),
            new HBox(10, ollama, refresh),
            install,
            Views.title(messages.get("ai.hardware.title")),
            hardware,
            Views.note(messages.get("ai.fit.note")),
            Views.title(messages.get("ai.models.title")),
            models,
            new HBox(8, useDefault, test, cancelTest, remove),
            details,
            testOutput,
            metrics,
            Views.title(messages.get("ai.pull.title")),
            Views.note(messages.get("ai.pull.note")),
            new HBox(8, pullName, pull, cancelPull),
            progress,
            pullText,
            Views.title(messages.get("ai.queue.title")),
            queue,
            cancelQueued,
            Views.messageLine(viewModel),
            EngineCheckView.build(engineCheck, messages));
    content.getStyleClass().add("area");
    ScrollPane scroll = new ScrollPane(content);
    scroll.setFitToWidth(true);
    viewModel.refresh();
    viewModel.refreshQueue();
    return scroll;
  }
}
