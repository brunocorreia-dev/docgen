package io.github.brunocorreiadev.docgen.desktop.ai;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Objects;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Panel of the engine check: status, the test button and its result. Built in code. */
public final class EngineCheckView {

  private EngineCheckView() {}

  public static VBox build(EngineCheckViewModel viewModel, Messages messages) {
    Objects.requireNonNull(viewModel, "viewModel");
    Objects.requireNonNull(messages, "messages");

    Label title = new Label(messages.get("ai.engine.title"));
    title.getStyleClass().add("section-title");

    Label note = new Label(messages.get("ai.engine.note"));
    note.getStyleClass().add("content-body");
    note.setWrapText(true);

    Label status = new Label();
    status.textProperty().bind(viewModel.statusTextProperty());

    Button check = new Button(messages.get("ai.engine.check"));
    check.disableProperty().bind(viewModel.canCheckBinding().not());
    check.setOnAction(event -> viewModel.runCheck());

    Label result = new Label();
    result.setWrapText(true);
    result.textProperty().bind(viewModel.resultTextProperty());
    viewModel
        .outcomeProperty()
        .addListener((obs, old, now) -> {
          result.getStyleClass().removeAll("result-success", "result-failure");
          switch (now) {
            case SUCCESS -> result.getStyleClass().add("result-success");
            case FAILURE -> result.getStyleClass().add("result-failure");
            case NONE -> {}
          }
        });

    VBox panel = new VBox(title, note, status, check, result);
    panel.getStyleClass().add("engine-check");
    return panel;
  }
}
