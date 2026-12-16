package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.Locale;

/** Kind of requirement. */
public enum RequirementCategory {
  FUNCTIONAL,
  NON_FUNCTIONAL,
  CONSTRAINT,
  BUSINESS_RULE;

  /** Name on the engine contract (lowercase). */
  public String contract() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Reads a contract name back. */
  public static RequirementCategory fromContract(String value) {
    return valueOf(value.toUpperCase(Locale.ROOT));
  }
}
