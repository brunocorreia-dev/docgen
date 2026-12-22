package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;

/**
 * A change set stopped halfway, and some of the files it had changed could not be put back (D-48).
 *
 * <p>This is the only way a change set that failed leaves something behind, so whoever catches it
 * has to say so and name the files: "nothing was written" would be false.
 */
public final class RollbackIncompleteException extends RuntimeException {

  private final transient List<String> files;

  /**
   * @param files the files that are not as they were before the change set
   * @param cause what stopped the write; null when it was a file somebody else had changed
   */
  RollbackIncompleteException(List<String> files, RuntimeException cause) {
    super(
        (files.size() == 1 ? "1 file" : files.size() + " files")
            + " could not be put back: "
            + ChangePreparer.named(files),
        cause);
    this.files = List.copyOf(files);
  }

  public List<String> files() {
    return files;
  }
}
