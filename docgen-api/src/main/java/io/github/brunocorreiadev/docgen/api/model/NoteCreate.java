package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * The {@code NoteCreate} schema: a note the user writes. Strings checked against the contract's
 * enums and formats, so a wrong value is a field error instead of an unreadable body.
 *
 * <p>Whether a category needs a project is the Core's rule: project, decision notes need one;
 * preferences, principles, conventions and agent notes must have none.
 *
 * @param projectId null for a global note
 */
public record NoteCreate(
    @NotNull @Pattern(regexp = CATEGORIES, message = CATEGORY_MESSAGE) String category,
    @Pattern(regexp = UUID_PATTERN, message = "must be a UUID") String projectId,
    @NotNull @Size(min = 1, max = 200) String title,
    @NotNull @Size(min = 1, max = 100_000) String body) {

  static final String CATEGORIES =
      "PREFERENCE|PRINCIPLE|CONVENTION|OBJECTIVE|STACK|ARCHITECTURE|CONTEXT|DECISION|PROGRESS"
          + "|PROBLEM|SESSION|AGENT";

  static final String CATEGORY_MESSAGE = "must be one of: " + CATEGORIES;

  static final String UUID_PATTERN =
      "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

  public NoteContent content() {
    return new NoteContent(
        MemoryCategory.valueOf(category),
        projectId == null ? null : UUID.fromString(projectId),
        title,
        body);
  }
}
