package io.github.brunocorreiadev.docgen.desktop.shell;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShellViewModelTest {

  private final ShellViewModel viewModel = new ShellViewModel("1.0", Path.of("/data"));

  @Test
  void startsOnTheDashboard() {
    assertThat(viewModel.selectedSection()).isEqualTo(NavigationSection.DASHBOARD);
  }

  @Test
  void selectingASectionNotifiesListeners() {
    List<NavigationSection> seen = new ArrayList<>();
    viewModel.selectedSectionProperty().addListener((obs, old, now) -> seen.add(now));

    viewModel.select(NavigationSection.PROJECTS);
    viewModel.select(NavigationSection.SETTINGS);

    assertThat(seen).containsExactly(NavigationSection.PROJECTS, NavigationSection.SETTINGS);
    assertThat(viewModel.selectedSection()).isEqualTo(NavigationSection.SETTINGS);
  }

  @Test
  void rejectsNullSection() {
    assertThatNullPointerException().isThrownBy(() -> viewModel.select(null));
  }

  @Test
  void labelKeysFollowTheBundleConvention() {
    assertThat(NavigationSection.AI.labelKey()).isEqualTo("nav.ai");
  }
}
