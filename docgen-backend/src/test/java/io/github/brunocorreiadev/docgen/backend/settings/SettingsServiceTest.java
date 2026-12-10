package io.github.brunocorreiadev.docgen.backend.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsServiceTest {

  @TempDir Path temp;

  private BackendContext backend;
  private SettingsService settings;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    settings = backend.bean(SettingsService.class);
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  @Test
  void unsetValuesReadAsTheirDocumentedDefaults() {
    assertThat(settings.get(Settings.UI_LANGUAGE)).isEqualTo("pt-BR");
    assertThat(settings.get(project, Settings.FILES_RESPECT_GITIGNORE)).isEqualTo("true");
    assertThat(settings.get(project, Settings.FILES_EXCLUDE_PATTERNS)).isEmpty();
  }

  @Test
  void writesReadsAndResets() {
    settings.set(Settings.UI_LANGUAGE, "en");
    settings.set(Settings.UI_LANGUAGE, "pt-BR");
    settings.set(project, Settings.FILES_EXCLUDE_PATTERNS, "*.log\nbuild/");

    assertThat(settings.get(Settings.UI_LANGUAGE)).isEqualTo("pt-BR");
    assertThat(settings.get(project, Settings.FILES_EXCLUDE_PATTERNS)).isEqualTo("*.log\nbuild/");

    settings.reset(project, Settings.FILES_EXCLUDE_PATTERNS);
    assertThat(settings.get(project, Settings.FILES_EXCLUDE_PATTERNS)).isEmpty();
  }

  @Test
  void valuesAreKeptPerProject() throws IOException {
    Path otherRepository = Files.createDirectories(temp.resolve("other"));
    UUID other =
        backend.bean(ProjectService.class).create("other", otherRepository.toString()).id();

    settings.set(project, Settings.FILES_RESPECT_GITIGNORE, "false");

    assertThat(settings.get(other, Settings.FILES_RESPECT_GITIGNORE)).isEqualTo("true");
  }

  @Test
  void refusesInvalidValuesWrongScopeAndUnknownProjects() {
    assertThatThrownBy(() -> settings.set(Settings.UI_LANGUAGE, "fr"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> settings.set(project, Settings.FILES_RESPECT_GITIGNORE, "yes"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> settings.set(project, Settings.FILES_EXCLUDE_PATTERNS, "a\u0000b"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settings.set(
                project,
                Settings.FILES_EXCLUDE_PATTERNS,
                "x".repeat(SettingDefinition.MAX_VALUE_LENGTH + 1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> settings.get(project, Settings.UI_LANGUAGE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> settings.get(Settings.FILES_RESPECT_GITIGNORE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> settings.set(UUID.randomUUID(), Settings.FILES_RESPECT_GITIGNORE, "false"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void everyDefinitionHasAValidKeyAndDefault() {
    assertThat(Settings.ALL)
        .allSatisfy(
            definition -> assertThat(definition.isValid(definition.defaultValue())).isTrue())
        .extracting(SettingDefinition::key)
        .doesNotHaveDuplicates();
    assertThatThrownBy(() ->
            new SettingDefinition(
                "Bad Key", SettingDefinition.Scope.APPLICATION, "", value -> true))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
