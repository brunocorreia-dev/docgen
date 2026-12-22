package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;

/**
 * The files the Executor wants to change, as the model wrote them: untrusted until {@link
 * ChangePreparer} has checked them against the repository.
 *
 * @param files may be empty, when the step needs no change
 */
public record ChangeDraft(String summary, List<File> files) {

  public ChangeDraft {
    files = List.copyOf(files);
  }

  /**
   * @param content the whole content of a new file; null for the other actions
   * @param edits the excerpts to replace in an existing file, in order; empty for the others
   */
  public record File(ChangeAction action, String path, String content, List<Edit> edits) {

    public File {
      edits = List.copyOf(edits);
    }
  }

  /**
   * @param find text that appears exactly once in the file
   * @param replace what takes its place; may be empty
   */
  public record Edit(String find, String replace) {}
}
