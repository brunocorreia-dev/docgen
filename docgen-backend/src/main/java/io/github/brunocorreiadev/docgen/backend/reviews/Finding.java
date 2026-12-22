package io.github.brunocorreiadev.docgen.backend.reviews;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.Objects;

/**
 * Something a review found.
 *
 * @param path the file it is about, or null; as the model wrote it, when it comes from the model
 * @param suggestion what to do about it, or null
 */
public record Finding(
    FindingSource source,
    FindingCategory category,
    FindingSeverity severity,
    String path,
    String message,
    String suggestion) {

  static final int MAX_PATH_LENGTH = 1024;
  static final int MAX_TEXT_LENGTH = 2000;

  public Finding {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(category, "category");
    Objects.requireNonNull(severity, "severity");
    path = blankToNull(TaskText.clean(path, MAX_PATH_LENGTH));
    message = Objects.requireNonNullElse(TaskText.clean(message, MAX_TEXT_LENGTH), "");
    suggestion = blankToNull(TaskText.clean(suggestion, MAX_TEXT_LENGTH));
  }

  /** Found by a rule of DocGen. */
  public static Finding rule(
      FindingCategory category, FindingSeverity severity, String path, String message) {
    return new Finding(FindingSource.DOCGEN, category, severity, path, message, null);
  }

  /** Whether the result is not ready while this stands. */
  public boolean mustBeSolved() {
    return source == FindingSource.MODEL && severity == FindingSeverity.HIGH;
  }

  private static String blankToNull(String text) {
    return text == null || text.isBlank() ? null : text;
  }
}
