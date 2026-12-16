package io.github.brunocorreiadev.docgen.desktop.requirements;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ReviewFinding;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementCategory;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementInfo;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementPriority;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementStatus;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownView;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** The requirements area: list and form, the model's review, and REQUIREMENTS.md. */
public final class RequirementsView {

  private RequirementsView() {}

  public static VBox build(RequirementsViewModel viewModel, Messages messages) {
    Dialogs dialogs = new Dialogs(messages);
    BooleanBinding noProject = viewModel.currentProjectProperty().isNull();

    Label project = new Label(messages.get("project.none"));
    viewModel
        .currentProjectProperty()
        .addListener((obs, old, now) ->
            project.setText(
                now == null
                    ? messages.get("project.none")
                    : messages.format("project.current", now.name())));

    TabPane tabs =
        new TabPane(
            new Tab(messages.get("requirements.tab.list"), catalog(viewModel, messages, dialogs)),
            new Tab(messages.get("requirements.tab.review"), review(viewModel, messages)));
    tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
    tabs.disableProperty().bind(noProject);
    VBox.setVgrow(tabs, Priority.ALWAYS);

    Button render = new Button(messages.get("requirements.document.render"));
    render.disableProperty().bind(noProject.or(Bindings.isEmpty(viewModel.requirements())));
    render.setOnAction(event -> viewModel.renderDocument());

    return new VBox(
        10,
        project,
        Views.note(messages.get("requirements.note")),
        new HBox(8, render),
        Views.messageLine(viewModel),
        tabs);
  }

  private static SplitPane catalog(
      RequirementsViewModel viewModel, Messages messages, Dialogs dialogs) {
    ListView<RequirementInfo> list = new ListView<>(viewModel.requirements());
    list.setCellFactory(view -> new RequirementCell(messages));
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((obs, old, now) -> {
          if (now != null) {
            viewModel.select(now);
          }
        });
    list.setPlaceholder(new Label(messages.get("requirements.empty")));

    TextField title = new TextField();
    title.textProperty().bindBidirectional(viewModel.titleProperty());
    title.setPromptText(messages.get("requirements.field.title"));
    TextArea description = new TextArea();
    description.textProperty().bindBidirectional(viewModel.descriptionProperty());
    description.setWrapText(true);
    description.setPrefRowCount(6);
    description.setPromptText(messages.get("requirements.field.description.hint"));
    ChoiceBox<RequirementCategory> category =
        choice(RequirementCategory.values(), "requirements.category.", messages);
    category.valueProperty().bindBidirectional(viewModel.categoryProperty());
    ChoiceBox<RequirementPriority> priority =
        choice(RequirementPriority.values(), "requirements.priority.", messages);
    priority.valueProperty().bindBidirectional(viewModel.priorityProperty());

    GridPane form = new GridPane();
    form.setHgap(8);
    form.setVgap(8);
    form.addRow(0, new Label(messages.get("requirements.field.title")), title);
    form.addRow(1, new Label(messages.get("requirements.field.category")), category);
    form.addRow(2, new Label(messages.get("requirements.field.priority")), priority);
    form.addRow(3, new Label(messages.get("requirements.field.description")), description);
    GridPane.setHgrow(title, Priority.ALWAYS);
    GridPane.setHgrow(description, Priority.ALWAYS);

    BooleanBinding nothingSelected = viewModel.selectedProperty().isNull();
    Button add = new Button(messages.get("requirements.new"));
    add.setOnAction(event -> {
      list.getSelectionModel().clearSelection();
      viewModel.newRequirement();
    });
    Button save = new Button(messages.get("requirements.save"));
    save.setDefaultButton(true);
    save.setOnAction(event -> viewModel.save());
    Button approve = new Button();
    approve
        .textProperty()
        .bind(
            Bindings.createStringBinding(
                () -> {
                  RequirementInfo selected = viewModel.selectedProperty().get();
                  return selected != null && selected.status() == RequirementStatus.APPROVED
                      ? messages.get("requirements.back-to-draft")
                      : messages.get("requirements.approve");
                },
                viewModel.selectedProperty()));
    approve.disableProperty().bind(nothingSelected);
    approve.setOnAction(event -> viewModel.toggleApproval());
    Button delete = new Button(messages.get("requirements.delete"));
    delete.disableProperty().bind(nothingSelected);
    delete.setOnAction(event -> {
      RequirementInfo selected = viewModel.selectedProperty().get();
      if (selected != null
          && dialogs.confirm(
              messages.get("requirements.delete.title"),
              messages.format("requirements.delete.body", selected.code()),
              messages.get("requirements.delete"))) {
        list.getSelectionModel().clearSelection();
        viewModel.delete();
      }
    });
    Label editing = new Label();
    editing
        .textProperty()
        .bind(
            Bindings.createStringBinding(
                () -> {
                  RequirementInfo selected = viewModel.selectedProperty().get();
                  return selected == null
                      ? messages.get("requirements.editing.new")
                      : messages.format("requirements.editing", selected.code());
                },
                viewModel.selectedProperty()));

    VBox right = new VBox(8, editing, form, new HBox(8, add, save, approve, delete));
    SplitPane split = new SplitPane(list, right);
    split.setDividerPositions(0.4);
    return split;
  }

  private static VBox review(RequirementsViewModel viewModel, Messages messages) {
    Button run = new Button(messages.get("requirements.review.run"));
    run.disableProperty()
        .bind(
            Bindings.isEmpty(viewModel.requirements()).or(viewModel.runningProperty().isNotNull()));
    run.setOnAction(event -> viewModel.review());
    Button cancel = new Button(messages.get("ai.cancel"));
    cancel.disableProperty().bind(viewModel.runningProperty().isNull());
    cancel.setOnAction(event -> viewModel.cancel());
    Label progress = new Label();
    progress.textProperty().bind(viewModel.progressProperty());

    ScrollPane report = new MarkdownView(messages).bound(viewModel.reviewMarkdownProperty());
    VBox.setVgrow(report, Priority.ALWAYS);

    ListView<ReviewFinding> suggestions = new ListView<>(viewModel.suggestions());
    suggestions.setPrefHeight(150);
    suggestions.setPlaceholder(new Label(messages.get("requirements.suggestions.empty")));
    suggestions.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(ReviewFinding finding, boolean empty) {
            super.updateItem(finding, empty);
            setText(
                empty || finding == null || finding.suggestedRequirement() == null
                    ? null
                    : SafeText.name(finding.suggestedRequirement().title())
                        + " — "
                        + SafeText.name(finding.suggestedRequirement().description()));
          }
        });
    Button accept = new Button(messages.get("requirements.suggestion.accept"));
    accept.disableProperty().bind(suggestions.getSelectionModel().selectedItemProperty().isNull());
    accept.setOnAction(
        event -> viewModel.accept(suggestions.getSelectionModel().getSelectedItem()));

    return new VBox(
        8,
        Views.note(messages.get("requirements.review.note")),
        new HBox(8, run, cancel, progress),
        report,
        new Label(messages.get("requirements.suggestions")),
        suggestions,
        accept);
  }

  private static <E extends Enum<E>> ChoiceBox<E> choice(
      E[] values, String keyPrefix, Messages messages) {
    ChoiceBox<E> box = new ChoiceBox<>();
    box.getItems().setAll(values);
    box.setConverter(
        new StringConverter<>() {
          @Override
          public String toString(E value) {
            return value == null ? "" : messages.get(keyPrefix + value.name());
          }

          @Override
          public E fromString(String text) {
            return null;
          }
        });
    return box;
  }

  /** One requirement: code, title (shown safely), category, priority and status. */
  private static final class RequirementCell extends ListCell<RequirementInfo> {
    private final Messages messages;

    RequirementCell(Messages messages) {
      this.messages = messages;
    }

    @Override
    protected void updateItem(RequirementInfo item, boolean empty) {
      super.updateItem(item, empty);
      if (empty || item == null) {
        setText(null);
        return;
      }
      setText(
          item.code()
              + "  "
              + SafeText.name(item.title())
              + "\n"
              + messages.get("requirements.category." + item.category().name())
              + " · "
              + messages.get("requirements.priority." + item.priority().name())
              + " · "
              + messages.get("requirements.status." + item.status().name()));
    }
  }
}
