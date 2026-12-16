package io.github.brunocorreiadev.docgen.desktop.documents;

import io.github.brunocorreiadev.docgen.backend.documents.ApplyPreview;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownView;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.io.File;
import java.util.Arrays;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.util.StringConverter;

/** The documents area: versions on the left; view, edit and difference tabs; writes confirmed. */
public final class DocumentsView {

  private DocumentsView() {}

  public static VBox build(DocumentsViewModel viewModel, Messages messages) {
    Dialogs dialogs = new Dialogs(messages);
    BooleanBinding noProject = viewModel.currentProjectProperty().isNull();
    BooleanBinding noVersion = viewModel.selectedProperty().isNull();

    ChoiceBox<DocumentKind> kind = new ChoiceBox<>();
    kind.getItems()
        .setAll(
            Arrays.stream(DocumentKind.values()).filter(DocumentKind::generatedByModel).toList());
    kind.setConverter(
        new StringConverter<>() {
          @Override
          public String toString(DocumentKind value) {
            return value == null ? "" : messages.get("documents.kind." + value.name());
          }

          @Override
          public DocumentKind fromString(String text) {
            return null;
          }
        });
    kind.valueProperty().bindBidirectional(viewModel.kindProperty());
    Button generate = new Button(messages.get("documents.generate"));
    generate.disableProperty().bind(noProject.or(viewModel.generatingProperty().isNotNull()));
    generate.setOnAction(event -> viewModel.generate());
    Button cancel = new Button(messages.get("ai.cancel"));
    cancel.disableProperty().bind(viewModel.generatingProperty().isNull());
    cancel.setOnAction(event -> viewModel.cancel());
    Button importButton = new Button(messages.get("documents.import"));
    importButton.disableProperty().bind(viewModel.documentProperty().isNull());
    importButton.setOnAction(event -> viewModel.importFromRepository());
    Label progress = new Label();
    progress.textProperty().bind(viewModel.progressProperty());

    ListView<DocumentVersionInfo> versions = new ListView<>(viewModel.versions());
    versions.setPrefWidth(250);
    versions.setPlaceholder(new Label(messages.get("documents.versions.empty")));
    versions.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(DocumentVersionInfo item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
              setText(null);
              return;
            }
            String text =
                messages.format(
                    "documents.version",
                    item.number(),
                    messages.get("documents.source." + item.source().name()),
                    Formats.dateTime(item.createdAt(), messages.locale()));
            if (item.appliedAt() != null) {
              text += "\n" + messages.get("documents.version.applied");
            }
            setText(text);
          }
        });
    versions
        .getSelectionModel()
        .selectedItemProperty()
        .addListener((obs, old, now) -> {
          if (now != null && !now.equals(viewModel.selectedProperty().get())) {
            viewModel.select(now);
          }
        });
    viewModel
        .selectedProperty()
        .addListener((obs, old, now) -> {
          if (now == null) {
            versions.getSelectionModel().clearSelection();
          } else if (!now.equals(versions.getSelectionModel().getSelectedItem())) {
            versions.getSelectionModel().select(now);
          }
        });

    // Tabs
    var preview = new MarkdownView(messages).bound(viewModel.contentProperty());
    TextArea editor = new TextArea();
    editor.getStyleClass().add("code-area");
    editor.textProperty().bindBidirectional(viewModel.editorProperty());
    VBox.setVgrow(editor, Priority.ALWAYS);
    Button save = new Button(messages.get("documents.edit.save"));
    save.disableProperty().bind(noVersion);
    save.setOnAction(event -> viewModel.saveEdit());
    VBox editBox = new VBox(8, Views.note(messages.get("documents.edit.note")), editor, save);
    TextArea diff = new TextArea();
    diff.setEditable(false);
    diff.getStyleClass().add("code-area");
    diff.textProperty().bind(viewModel.diffProperty());
    TabPane tabs =
        new TabPane(
            new Tab(messages.get("documents.tab.view"), preview),
            new Tab(messages.get("documents.tab.edit"), editBox),
            new Tab(messages.get("documents.tab.diff"), diff));
    tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
    HBox.setHgrow(tabs, Priority.ALWAYS);

    Button apply = new Button(messages.get("documents.apply"));
    apply.disableProperty().bind(noVersion);
    apply.setOnAction(
        event -> viewModel.apply(changes -> confirmApply(dialogs, messages, changes)));
    Button export = new Button(messages.get("documents.export"));
    export.disableProperty().bind(noVersion);
    export.setOnAction(event -> {
      DirectoryChooser chooser = new DirectoryChooser();
      chooser.setTitle(messages.get("documents.export"));
      File folder = chooser.showDialog(export.getScene().getWindow());
      if (folder != null) {
        viewModel.export(
            folder.toPath(),
            question ->
                dialogs.confirm(
                    messages.get("documents.export"),
                    messages.format(
                        question.replaces()
                            ? "documents.export.confirm.replace"
                            : "documents.export.confirm",
                        question.fileName(),
                        question.directory()),
                    messages.get("documents.export")));
      }
    });

    HBox middle = new HBox(12, versions, tabs);
    VBox.setVgrow(middle, Priority.ALWAYS);
    return new VBox(
        10,
        Views.note(messages.get("documents.note")),
        new HBox(8, kind, generate, cancel, importButton, progress),
        Views.messageLine(viewModel),
        middle,
        new HBox(8, apply, export));
  }

  private static boolean confirmApply(Dialogs dialogs, Messages messages, ApplyPreview preview) {
    TextArea details = new TextArea(DocumentsViewModel.diffText(preview.diff()));
    details.setEditable(false);
    details.getStyleClass().add("code-area");
    details.setPrefRowCount(18);
    return dialogs.confirm(
        messages.get("documents.apply"),
        messages.format(
            preview.currentSha256().isPresent()
                ? "documents.apply.confirm.replace"
                : "documents.apply.confirm.create",
            preview.targetPath(),
            preview.version().number()),
        messages.get("documents.apply.write"),
        details);
  }
}
