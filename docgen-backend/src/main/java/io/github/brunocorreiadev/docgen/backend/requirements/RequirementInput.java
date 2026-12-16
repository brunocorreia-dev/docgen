package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.Objects;

/** What the user types for a requirement; validated before anything is stored. */
public record RequirementInput(
    String title, String description, RequirementCategory category, RequirementPriority priority) {

  public static final int MAX_TITLE = 200;
  public static final int MAX_DESCRIPTION = 5000;

  public RequirementInput {
    Objects.requireNonNull(category, "category");
    Objects.requireNonNull(priority, "priority");
    title = title == null ? "" : title.strip();
    description = description == null ? "" : description.strip();
    if (title.isEmpty() || title.length() > MAX_TITLE) {
      throw new IllegalArgumentException("The title must have 1 to " + MAX_TITLE + " characters");
    }
    if (description.length() > MAX_DESCRIPTION) {
      throw new IllegalArgumentException(
          "The description must have at most " + MAX_DESCRIPTION + " characters");
    }
  }
}
