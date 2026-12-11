package io.github.brunocorreiadev.docgen.desktop.analysis;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownView;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The analysis area: run, cancel, and the latest report rendered safely. */
public final class AnalysisView {

  private AnalysisView() {}

  public static VBox build(AnalysisViewModel viewModel, Messages messages) {
    Label project = new Label();
    viewModel
        .currentProjectProperty()
        .addListener((obs, old, now) ->
            project.setText(
                now == null
                    ? messages.get("project.none")
                    : messages.format("project.current", now.name())));
    project.setText(messages.get("project.none"));

    Button analyze = new Button(messages.get("analysis.run"));
    analyze
        .disableProperty()
        .bind(
            viewModel
                .currentProjectProperty()
                .isNull()
                .or(viewModel.runningProperty().isNotNull()));
    analyze.setOnAction(event -> viewModel.analyze());
    Button cancel = new Button(messages.get("ai.cancel"));
    cancel.disableProperty().bind(viewModel.runningProperty().isNull());
    cancel.setOnAction(event -> viewModel.cancel());
    Label progress = new Label();
    progress.textProperty().bind(viewModel.progressProperty());

    ScrollPane report = new MarkdownView(messages).bound(viewModel.reportMarkdownProperty());
    VBox.setVgrow(report, Priority.ALWAYS);

    return new VBox(
        10,
        project,
        Views.note(messages.get("analysis.note")),
        new HBox(8, analyze, cancel, progress),
        Views.messageLine(viewModel),
        report);
  }
}
