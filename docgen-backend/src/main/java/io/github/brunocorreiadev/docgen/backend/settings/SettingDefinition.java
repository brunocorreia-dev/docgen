package io.github.brunocorreiadev.docgen.backend.settings;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * A known setting: its key, where it applies, its default and which values it accepts. Only keys
 * defined in {@link Settings} can be read or written, so a typo cannot create a silent setting.
 */
public record SettingDefinition(
    String key, Scope scope, String defaultValue, Predicate<String> accepts) {

  /** Global, or one value per project. */
  public enum Scope {
    APPLICATION,
    PROJECT
  }

  /** Longest stored value, in characters (matches the database columns). */
  public static final int MAX_VALUE_LENGTH = 4000;

  private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)*");

  public SettingDefinition {
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(scope, "scope");
    Objects.requireNonNull(defaultValue, "defaultValue");
    Objects.requireNonNull(accepts, "accepts");
    if (key.length() > 100 || !KEY.matcher(key).matches()) {
      throw new IllegalArgumentException("Invalid setting key: " + key);
    }
    if (!isValid(defaultValue, accepts)) {
      throw new IllegalArgumentException("Default of " + key + " is not an accepted value");
    }
  }

  /** Whether {@code value} may be stored for this setting. */
  public boolean isValid(String value) {
    return isValid(value, accepts);
  }

  private static boolean isValid(String value, Predicate<String> accepts) {
    return value != null && value.length() <= MAX_VALUE_LENGTH && accepts.test(value);
  }
}
