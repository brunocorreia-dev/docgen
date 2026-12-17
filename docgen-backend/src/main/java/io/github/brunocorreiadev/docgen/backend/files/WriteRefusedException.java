package io.github.brunocorreiadev.docgen.backend.files;

/** A write to the user's files was refused before anything was changed. */
public class WriteRefusedException extends RuntimeException {

  /** Why the write was refused. */
  public enum Problem {
    /** The user did not confirm this write. */
    NOT_CONFIRMED,
    /** The project does not allow DocGen to write into its repository. */
    WRITE_NOT_ALLOWED,
    /** The target is absolute, has {@code ..} or empty segments, or leaves the allowed root. */
    OUTSIDE_ROOT,
    /**
     * A name on the way to the target has a control or invisible character, ends with a dot or a
     * space, or is reserved on Windows ({@code CON}, {@code NUL}, {@code COM1}...) (T-06).
     */
    INVALID_NAME,
    /** A directory or the file on the way to the target is a symbolic link. */
    SYMBOLIC_LINK,
    /** The target's directory does not exist. */
    NO_PARENT_DIRECTORY,
    /** The target exists but is not a regular file. */
    NOT_A_FILE,
    /** The file changed since the user reviewed it (or appeared, or disappeared). */
    CONFLICT,
    /** The target directory for an export is not acceptable. */
    INVALID_EXPORT_DIRECTORY,
    /**
     * The file a document would replace cannot be kept as a version of the document: it is not
     * UTF-8 text, or it is too long (ADR 0010).
     */
    PREVIOUS_NOT_KEPT
  }

  private final Problem problem;

  public WriteRefusedException(Problem problem, String detail) {
    super(problem + ": " + detail);
    this.problem = problem;
  }

  public Problem problem() {
    return problem;
  }
}
