package io.github.brunocorreiadev.docgen.desktop.projects;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.io.File;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

/** The projects area. Built in code; every action that changes something asks first. */
public final class ProjectsView {

  private ProjectsView() {}

  public static VBox build(ProjectsViewModel viewModel, Messages messages) {
    Dialogs dialogs = new Dialogs(messages);

    ListView<ProjectInfo> list = new ListView<>(viewModel.projects());
    list.setPrefWidth(260);
    list.setMinWidth(200);
    list.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(ProjectInfo item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : SafeText.name(item.name()));
          }
        });
    list.setPlaceholder(new Label(messages.get("projects.empty")));
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((obs, old, now) -> {
          ProjectInfo current = viewModel.currentProjectProperty().get();
          if (now != null && (current == null || !current.id().equals(now.id()))) {
            viewModel.open(now);
          }
        });

    // New project
    TextField name = new TextField();
    name.setPromptText(messages.get("projects.new.name"));
    name.textProperty().bindBidirectional(viewModel.newNameProperty());
    TextField path = new TextField();
    path.setPromptText(messages.get("projects.new.path"));
    path.textProperty().bindBidirectional(viewModel.newPathProperty());
    HBox.setHgrow(path, Priority.ALWAYS);
    Button choose = new Button(messages.get("projects.new.choose"));
    choose.setOnAction(event -> {
      DirectoryChooser chooser = new DirectoryChooser();
      chooser.setTitle(messages.get("projects.new.choose"));
      File folder = chooser.showDialog(choose.getScene().getWindow());
      if (folder != null) {
        path.setText(folder.getAbsolutePath());
        if (name.getText().isBlank()) {
          name.setText(folder.getName());
        }
      }
    });
    Button create = new Button(messages.get("projects.new.create"));
    create
        .disableProperty()
        .bind(
            Bindings.createBooleanBinding(
                    () -> path.getText().isBlank() || name.getText().isBlank(),
                    path.textProperty(),
                    name.textProperty())
                .or(viewModel.busyProperty()));
    create.setOnAction(event -> viewModel.create());
    VBox creation =
        new VBox(
            8,
            Views.title(messages.get("projects.new.title")),
            Views.note(messages.get("projects.new.note")),
            name,
            new HBox(8, path, choose),
            create);

    // Current project
    Label currentPath = new Label();
    currentPath.setWrapText(true);
    Label status = new Label();
    CheckBox write = new CheckBox(messages.get("projects.write"));
    CheckBox gitignore = new CheckBox(messages.get("projects.rules.gitignore"));
    gitignore.selectedProperty().bindBidirectional(viewModel.respectGitignoreProperty());
    TextArea patterns = new TextArea();
    patterns.setPromptText(messages.get("projects.rules.patterns.prompt"));
    patterns.setPrefRowCount(4);
    patterns.textProperty().bindBidirectional(viewModel.excludePatternsProperty());
    Button save = new Button(messages.get("projects.rules.save"));
    save.setOnAction(event -> viewModel.saveFileRules());
    Button remove = new Button(messages.get("projects.remove"));
    remove.setOnAction(event -> {
      ProjectInfo current = viewModel.currentProjectProperty().get();
      boolean confirmed =
          current != null
              && dialogs.confirm(
                  messages.get("projects.remove"),
                  messages.format("projects.remove.confirm", SafeText.name(current.name())),
                  messages.get("projects.remove"));
      viewModel.remove(confirmed);
    });
    write.setOnAction(event -> {
      boolean allow = write.isSelected();
      boolean confirmed =
          !allow
              || dialogs.confirm(
                  messages.get("projects.write"),
                  messages.get("projects.write.confirm"),
                  messages.get("projects.write.allow"));
      if (allow && !confirmed) {
        write.setSelected(false);
      }
      viewModel.setWriteAllowed(allow, confirmed);
    });

    GridPane details = new GridPane();
    details.setHgap(8);
    details.setVgap(6);
    details.addRow(0, new Label(messages.get("projects.path")), currentPath);
    details.addRow(1, new Label(messages.get("projects.status")), status);
    VBox currentBox =
        new VBox(
            8,
            Views.title(messages.get("projects.current")),
            details,
            write,
            Views.note(messages.get("projects.write.note")),
            Views.title(messages.get("projects.rules.title")),
            Views.note(messages.get("projects.rules.note")),
            gitignore,
            new Label(messages.get("projects.rules.patterns")),
            patterns,
            new HBox(8, save, remove));

    Runnable showCurrent =
        () -> {
          ProjectInfo current = viewModel.currentProjectProperty().get();
          currentBox.setDisable(current == null);
          currentPath.setText(
              current == null ? "" : SafeText.name(current.repositoryPath().toString()));
          write.setSelected(current != null && current.repositoryWriteAllowed());
          var repository = viewModel.repositoryStatusProperty().get();
          status.setText(
              repository == null ? "" : messages.get("projects.status." + repository.name()));
          if (current != null) {
            for (ProjectInfo item : list.getItems()) {
              if (item.id().equals(current.id())) {
                list.getSelectionModel().select(item);
              }
            }
          } else {
            list.getSelectionModel().clearSelection();
          }
        };
    viewModel.currentProjectProperty().addListener((obs, old, now) -> showCurrent.run());
    viewModel.repositoryStatusProperty().addListener((obs, old, now) -> showCurrent.run());
    showCurrent.run();

    VBox right = new VBox(18, creation, currentBox);
    HBox.setHgrow(right, Priority.ALWAYS);
    HBox columns = new HBox(18, list, right);
    VBox.setVgrow(columns, Priority.ALWAYS);
    VBox root = new VBox(10, columns, Views.messageLine(viewModel));
    root.setPadding(new Insets(12, 0, 0, 0));
    viewModel.refresh();
    return root;
  }
}
