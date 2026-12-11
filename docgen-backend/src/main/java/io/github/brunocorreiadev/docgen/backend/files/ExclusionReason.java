package io.github.brunocorreiadev.docgen.backend.files;

/** Why the file guardian left a path out of the inventory or of a context package. */
public enum ExclusionReason {
  /** Matched a {@code .gitignore} rule (D-14). */
  GITIGNORE,
  /** Matched one of the project's own exclusion rules. */
  PROJECT_RULE,
  /** A directory DocGen never reads, such as {@code .git} or {@code node_modules}. */
  DEFAULT_DIRECTORY,
  /** A file that usually holds credentials or keys; this rule cannot be turned off. */
  SENSITIVE_FILE,
  /** Symbolic links are never followed. */
  SYMBOLIC_LINK,
  /** Not a regular file or directory (device, socket, pipe). */
  SPECIAL_FILE,
  /** Deeper than the depth limit. */
  DEPTH_LIMIT,
  /** The inventory reached its limit of entries. */
  ENTRY_LIMIT,
  /** Larger than the per-file limit. */
  TOO_LARGE,
  /** Binary content, or text that is not valid UTF-8. */
  BINARY,
  /** Could not be read (permissions, or it changed while being read). */
  UNREADABLE,
  /** The context package reached its total size limit. */
  TOTAL_SIZE_LIMIT,
  /** The context package reached its limit of files. */
  FILE_COUNT_LIMIT
}
