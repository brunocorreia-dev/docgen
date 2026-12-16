package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.Locale;

/** MoSCoW priority. */
public enum RequirementPriority {
  MUST,
  SHOULD,
  COULD,
  WONT;

  /** Name on the engine contract (lowercase). */
  public String contract() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Reads a contract name back. */
  public static RequirementPriority fromContract(String value) {
    return valueOf(value.toUpperCase(Locale.ROOT));
  }
}
