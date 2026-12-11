package io.github.brunocorreiadev.docgen.backend.settings;

import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition.Scope;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Every setting DocGen knows, with its default (EP02-T06). Defaults are documented in the backend
 * README; a stored value only exists once the user changes it.
 */
public final class Settings {

  /** The contract's {@code ModelName}. */
  public static final Pattern MODEL_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}");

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

  /** Model used by analysis, documents and chat; empty until the user chooses one. */
  public static final SettingDefinition AI_MODEL =
      new SettingDefinition(
          "ai.model",
          Scope.APPLICATION,
          "",
          value -> value.isEmpty() || MODEL_NAME.matcher(value).matches());

  /**
   * Context window, in tokens, asked of the model ({@code num_ctx}). Larger windows hold more of
   * the project but need more memory.
   */
  public static final SettingDefinition AI_CONTEXT_WINDOW =
      new SettingDefinition(
          "ai.context-window", Scope.APPLICATION, "8192", Settings::isContextWindow);

  /** All definitions. */
  public static final List<SettingDefinition> ALL =
      List.of(
          UI_LANGUAGE,
          FILES_RESPECT_GITIGNORE,
          FILES_EXCLUDE_PATTERNS,
          AI_MODEL,
          AI_CONTEXT_WINDOW);

  private static boolean isContextWindow(String value) {
    if (!value.matches("[0-9]{4,7}")) {
      return false;
    }
    int tokens = Integer.parseInt(value);
    return tokens >= 1024 && tokens <= 1_048_576;
  }

  private Settings() {}
}
