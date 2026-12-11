package io.github.brunocorreiadev.docgen.desktop.projects;

import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The projects area: register a repository, open a project, its write permission and file rules.
 * Opening a project makes it the current project of every other area.
 */
public final class ProjectsViewModel extends AsyncViewModel {

  /** What this area needs from the backend; {@code ProjectService} and settings in the app. */
  public interface Backend {
    List<ProjectInfo> list();

    ProjectInfo create(String name, String repositoryPath);

    OpenedProject open(UUID id);

    ProjectInfo setRepositoryWriteAllowed(UUID id, boolean allowed);

    void remove(UUID id);

    FileRules fileRules(UUID id);

    void saveFileRules(UUID id, FileRules rules);
  }

  /** The project's file settings: {@code .gitignore} on or off and its own exclusion patterns. */
  public record FileRules(boolean respectGitignore, String excludePatterns) {}

  private final Backend backend;
  private final ShellViewModel shell;
  private UUID opened;

  private final ObservableList<ProjectInfo> projects = FXCollections.observableArrayList();
  private final ObjectProperty<RepositoryStatus> repositoryStatus =
      new SimpleObjectProperty<>(this, "repositoryStatus");
  private final StringProperty newName = new SimpleStringProperty(this, "newName", "");
  private final StringProperty newPath = new SimpleStringProperty(this, "newPath", "");
  private final BooleanProperty respectGitignore =
      new SimpleBooleanProperty(this, "respectGitignore", true);
  private final StringProperty excludePatterns =
      new SimpleStringProperty(this, "excludePatterns", "");

  public ProjectsViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    // Another area may change the current project; read its repository status and rules then.
    shell
        .currentProjectProperty()
        .addListener((obs, old, now) -> {
          if (now != null && !now.id().equals(opened)) {
            open(now);
          }
        });
  }

  public CompletableFuture<Void> refresh() {
    return call(backend::list, projects::setAll);
  }

  /** Registers the repository typed or chosen; nothing in it is read or changed yet. */
  public CompletableFuture<Void> create() {
    String name = newName.get().strip();
    String path = newPath.get().strip();
    return call(
        () -> backend.create(name, path),
        created -> {
          newName.set("");
          newPath.set("");
          showInfo(messages.format("projects.created", created.name()));
          refresh().thenRun(() -> open(created));
        });
  }

  /** Makes the project current and checks that its repository is still there. */
  public CompletableFuture<Void> open(ProjectInfo project) {
    if (project == null) {
      opened = null;
      shell.setCurrentProject(null);
      repositoryStatus.set(null);
      return CompletableFuture.completedFuture(null);
    }
    UUID id = project.id();
    return call(
        () -> new Opened(backend.open(id), backend.fileRules(id)),
        result -> {
          opened = id;
          shell.setCurrentProject(result.project().project());
          repositoryStatus.set(result.project().repositoryStatus());
          respectGitignore.set(result.rules().respectGitignore());
          excludePatterns.set(result.rules().excludePatterns());
        });
  }

  private record Opened(OpenedProject project, FileRules rules) {}

  /**
   * Allows or forbids writing into the current project's repository. Allowing needs the user's
   * confirmation; forbidding does not.
   */
  public CompletableFuture<Void> setWriteAllowed(boolean allowed, boolean confirmed) {
    ProjectInfo current = shell.currentProject();
    if (current == null || (allowed && !confirmed)) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.setRepositoryWriteAllowed(current.id(), allowed),
        updated -> {
          shell.setCurrentProject(updated);
          replace(updated);
        });
  }

  public CompletableFuture<Void> saveFileRules() {
    ProjectInfo current = shell.currentProject();
    if (current == null) {
      return CompletableFuture.completedFuture(null);
    }
    FileRules rules = new FileRules(respectGitignore.get(), excludePatterns.get());
    return call(
        () -> {
          backend.saveFileRules(current.id(), rules);
          return rules;
        },
        saved -> showInfo(messages.get("projects.rules.saved")));
  }

  /** Removes the current project from DocGen; the repository on disk is not touched. */
  public CompletableFuture<Void> remove(boolean confirmed) {
    ProjectInfo current = shell.currentProject();
    if (current == null || !confirmed) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> {
          backend.remove(current.id());
          return current;
        },
        removed -> {
          opened = null;
          shell.setCurrentProject(null);
          repositoryStatus.set(null);
          projects.remove(removed);
          showInfo(messages.format("projects.removed", removed.name()));
        });
  }

  private void replace(ProjectInfo updated) {
    for (int i = 0; i < projects.size(); i++) {
      if (projects.get(i).id().equals(updated.id())) {
        projects.set(i, updated);
      }
    }
  }

  public ObservableList<ProjectInfo> projects() {
    return projects;
  }

  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return shell.currentProjectProperty();
  }

  public ReadOnlyObjectProperty<RepositoryStatus> repositoryStatusProperty() {
    return repositoryStatus;
  }

  public StringProperty newNameProperty() {
    return newName;
  }

  public StringProperty newPathProperty() {
    return newPath;
  }

  public BooleanProperty respectGitignoreProperty() {
    return respectGitignore;
  }

  public StringProperty excludePatternsProperty() {
    return excludePatterns;
  }
}
