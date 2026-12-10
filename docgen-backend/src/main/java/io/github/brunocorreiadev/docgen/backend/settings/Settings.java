package io.github.brunocorreiadev.docgen.backend.settings;

import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition.Scope;
import java.util.List;
import java.util.Set;

/**
 * Every setting DocGen knows, with its default (EP02-T06). Defaults are documented in the backend
 * README; a stored value only exists once the user changes it.
 */
public final class Settings {

  /** Interface language. */
  public static final SettingDefinition UI_LANGUAGE =
      new SettingDefinition(
          "ui.language", Scope.APPLICATION, "pt-BR", Set.of("pt-BR", "en")::contains);

  /** Whether the project's {@code .gitignore} rules exclude files from analysis. */
  public static final SettingDefinition FILES_RESPECT_GITIGNORE =
      new SettingDefinition(
          "files.respect-gitignore", Scope.PROJECT, "true", Set.of("true", "false")::contains);

  /**
   * The project's own exclusion rules, one pattern per line, applied on top of {@code .gitignore}
   * and the built-in sensitive-file list (which cannot be turned off).
   */
  public static final SettingDefinition FILES_EXCLUDE_PATTERNS =
      new SettingDefinition(
          "files.exclude-patterns",
          Scope.PROJECT,
          "",
          value -> value.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n'));

  /** All definitions. */
  public static final List<SettingDefinition> ALL =
      List.of(UI_LANGUAGE, FILES_RESPECT_GITIGNORE, FILES_EXCLUDE_PATTERNS);

  private Settings() {}
}
