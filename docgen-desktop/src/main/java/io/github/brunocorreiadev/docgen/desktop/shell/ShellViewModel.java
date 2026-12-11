package io.github.brunocorreiadev.docgen.desktop.shell;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.nio.file.Path;
import java.util.Objects;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

/**
 * State of the main window. Uses JavaFX properties only, so it is testable without starting the
 * JavaFX toolkit.
 */
public final class ShellViewModel {

  private final String version;
  private final Path dataDirectory;
  private final ObjectProperty<NavigationSection> selectedSection =
      new SimpleObjectProperty<>(this, "selectedSection", NavigationSection.DASHBOARD);

  private final ObjectProperty<ProjectInfo> currentProject =
      new SimpleObjectProperty<>(this, "currentProject");

  public ShellViewModel(String version, Path dataDirectory) {
    this.version = Objects.requireNonNull(version, "version");
    this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
  }

  public String version() {
    return version;
  }

  public Path dataDirectory() {
    return dataDirectory;
  }

  public ReadOnlyObjectProperty<NavigationSection> selectedSectionProperty() {
    return selectedSection;
  }

  public NavigationSection selectedSection() {
    return selectedSection.get();
  }

  public void select(NavigationSection section) {
    selectedSection.set(Objects.requireNonNull(section, "section"));
  }

  /** The project the areas work on; null until the user opens one. */
  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return currentProject;
  }

  public ProjectInfo currentProject() {
    return currentProject.get();
  }

  public void setCurrentProject(ProjectInfo project) {
    currentProject.set(project);
  }
}
