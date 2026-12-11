package io.github.brunocorreiadev.docgen.desktop.dashboard;

import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.desktop.ai.EngineCheckViewModel;
import io.github.brunocorreiadev.docgen.desktop.ai.ModelsViewModel;
import io.github.brunocorreiadev.docgen.desktop.history.HistoryViewModel;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.util.List;
import java.util.Optional;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** The dashboard: where things stand, and the next step. Reads the other areas' state only. */
public final class DashboardView {

  private static final int RECENT = 5;

  private DashboardView() {}

  public static VBox build(
      ShellViewModel shell,
      ModelsViewModel models,
      EngineCheckViewModel engine,
      HistoryViewModel history,
      Messages messages) {
    Label project = new Label();
    project
        .textProperty()
        .bind(
            Bindings.createStringBinding(
                () ->
                    shell.currentProject() == null
                        ? messages.get("dashboard.project.none")
                        : messages.format(
                            "dashboard.project",
                            SafeText.name(shell.currentProject().name()),
                            SafeText.name(shell.currentProject().repositoryPath().toString())),
                shell.currentProjectProperty()));
    project.setWrapText(true);
    Label engineStatus = new Label();
    engineStatus.textProperty().bind(engine.statusTextProperty());
    Label ollama = new Label();
    ollama.textProperty().bind(models.ollamaTextProperty());
    Label model = new Label();
    model
        .textProperty()
        .bind(
            Bindings.createStringBinding(
                () ->
                    models.defaultModelProperty().get().isEmpty()
                        ? messages.get("dashboard.model.none")
                        : messages.format("dashboard.model", models.defaultModelProperty().get()),
                models.defaultModelProperty()));

    VBox recent = new VBox(4);
    Runnable showRecent =
        () -> {
          recent.getChildren().clear();
          if (history.operations().isEmpty()) {
            recent.getChildren().add(new Label(messages.get("history.empty")));
          }
          for (OperationInfo operation :
              history.operations().subList(0, Math.min(RECENT, history.operations().size()))) {
            recent
                .getChildren()
                .add(
                    new Label(
                        messages.format(
                            "dashboard.operation",
                            Formats.dateTime(operation.createdAt(), messages.locale()),
                            typeOf(messages, operation.type()),
                            messages.get("history.state." + operation.state().name()))));
          }
        };
    history
        .operations()
        .addListener((ListChangeListener<OperationInfo>) change -> showRecent.run());
    showRecent.run();

    VBox steps = new VBox(4);
    Runnable showSteps =
        () -> {
          List<FirstSteps.Step> all =
              FirstSteps.of(
                  models.ollamaProperty().get(),
                  models.models().size(),
                  models.defaultModelProperty().get(),
                  shell.currentProject() != null,
                  history.operations());
          Optional<FirstSteps.Step> next = FirstSteps.next(all);
          steps.getChildren().clear();
          if (next.isEmpty()) {
            steps.getChildren().add(new Label(messages.get("dashboard.steps.complete")));
            return;
          }
          for (FirstSteps.Step step : all) {
            Label line =
                new Label(
                    messages.get(step.done() ? "dashboard.steps.done" : "dashboard.steps.todo")
                        + "  "
                        + messages.get("dashboard.step." + step.key()));
            line.setWrapText(true);
            if (step.equals(next.get())) {
              line.getStyleClass().add("first-step-next");
              Button go =
                  new Button(
                      messages.format(
                          "dashboard.steps.go", messages.get(step.section().labelKey())));
              go.setOnAction(event -> shell.select(step.section()));
              go.setMinWidth(Region.USE_PREF_SIZE);
              HBox.setHgrow(line, Priority.ALWAYS);
              HBox row = new HBox(8, line, go);
              row.setAlignment(Pos.CENTER_LEFT);
              steps.getChildren().add(row);
            } else {
              steps.getChildren().add(line);
            }
          }
        };
    InvalidationListener refreshSteps = observable -> showSteps.run();
    models.ollamaProperty().addListener(refreshSteps);
    models.models().addListener(refreshSteps);
    models.defaultModelProperty().addListener(refreshSteps);
    shell.currentProjectProperty().addListener(refreshSteps);
    history.operations().addListener(refreshSteps);
    showSteps.run();

    HBox shortcuts = new HBox(8);
    for (NavigationSection section :
        new NavigationSection[] {
          NavigationSection.PROJECTS,
          NavigationSection.ANALYSIS,
          NavigationSection.DOCUMENTS,
          NavigationSection.CHAT,
          NavigationSection.AI
        }) {
      Button button = new Button(messages.get(section.labelKey()));
      button.setOnAction(event -> shell.select(section));
      shortcuts.getChildren().add(button);
    }

    return new VBox(
        10,
        Views.note(messages.get("dashboard.intro")),
        Views.title(messages.get("dashboard.steps")),
        steps,
        Views.title(messages.get("dashboard.state")),
        project,
        engineStatus,
        ollama,
        model,
        shortcuts,
        Views.title(messages.get("dashboard.recent")),
        recent,
        Views.note(messages.get("dashboard.privacy")));
  }

  private static String typeOf(Messages messages, String type) {
    try {
      return messages.get("operation.type." + type);
    } catch (java.util.MissingResourceException unknown) {
      return type;
    }
  }
}
