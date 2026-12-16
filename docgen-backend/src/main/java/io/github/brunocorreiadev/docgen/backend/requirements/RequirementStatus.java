package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.Locale;

/** Whether the requirement was approved by the user. Suggestions from the model start as drafts. */
public enum RequirementStatus {
  DRAFT,
  APPROVED;

  /** Name on the engine contract (lowercase). */
  public String contract() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Reads a contract name back. */
  public static RequirementStatus fromContract(String value) {
    return valueOf(value.toUpperCase(Locale.ROOT));
  }
}
