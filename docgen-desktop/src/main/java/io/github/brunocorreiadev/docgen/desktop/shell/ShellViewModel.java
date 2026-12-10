package io.github.brunocorreiadev.docgen.desktop.shell;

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
}
