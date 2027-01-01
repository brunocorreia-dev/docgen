package io.github.brunocorreiadev.docgen.backend.persistence;

import java.util.Objects;

/** A backup that cannot be made, or that cannot be used. Nothing was changed. */
public final class BackupException extends RuntimeException {

  /** Why, for whoever decides what to tell the user. */
  public enum Reason {
    /** The file is no copy that DocGen made. */
    NOT_A_BACKUP,
    /** The file, or the database it was made from, does not read whole. */
    DAMAGED,
    /** The data directory has no key, so no copy can be opened with it. */
    NO_KEY,
    /**
     * The key does not open the copy: it was made with another one, so in another data directory,
     * account or computer. A database that was already damaged when it was copied looks the same.
     */
    OTHER_KEY,
    /** The folder to restore into is already there. */
    FOLDER_EXISTS,
    /** The disk has no room for the copy. */
    NO_SPACE
  }

  private final Reason reason;

  public BackupException(Reason reason, String message) {
    this(reason, message, null);
  }

  public BackupException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
