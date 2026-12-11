package io.github.brunocorreiadev.docgen.desktop.history;

import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/** The history area: operations with their model, times and outcome, newest first (EP09). */
public final class HistoryViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code OperationService} in the app. */
  public interface Backend {
    List<OperationInfo> recent();

    List<OperationInfo> history(UUID projectId);
  }

  private final Backend backend;
  private final ShellViewModel shell;
  private final Latest loads = new Latest();
  private final ObservableList<OperationInfo> operations = FXCollections.observableArrayList();
  private final BooleanProperty onlyCurrentProject =
      new SimpleBooleanProperty(this, "onlyCurrentProject", false);

  public HistoryViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    shell.currentProjectProperty().addListener((obs, old, now) -> refresh());
    onlyCurrentProject.addListener((obs, old, now) -> refresh());
  }

  public CompletableFuture<Void> refresh() {
    ProjectInfo project = shell.currentProject();
    boolean filtered = onlyCurrentProject.get() && project != null;
    long load = loads.start();
    return call(
        () -> filtered ? backend.history(project.id()) : backend.recent(),
        list -> {
          // Dropped when the project or the filter changed meanwhile: a newer refresh is on its
          // way.
          if (loads.isLatest(load)
              && Objects.equals(project, shell.currentProject())
              && filtered == onlyCurrentProject.get()) {
            operations.setAll(list);
          }
        });
  }

  public ObservableList<OperationInfo> operations() {
    return operations;
  }

  public BooleanProperty onlyCurrentProjectProperty() {
    return onlyCurrentProject;
  }
}
