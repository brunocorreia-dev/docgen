package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;

/**
 * A change set that passed every check, ready to be shown to the user.
 *
 * @param warnings what DocGen itself noticed; the model has no say in them
 */
public record PreparedChanges(String summary, List<FileChange> files, List<String> warnings) {

  public PreparedChanges {
    files = List.copyOf(files);
    warnings = List.copyOf(warnings);
  }
}
