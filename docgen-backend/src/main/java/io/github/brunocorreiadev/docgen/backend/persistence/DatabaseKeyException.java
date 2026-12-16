package io.github.brunocorreiadev.docgen.backend.persistence;

/**
 * The database key is missing, damaged, unreadable by this user account, or does not open the
 * database. The application does not start, and nothing in the data directory is changed or
 * deleted: the user decides what to do with the data (ADR 0008).
 */
public class DatabaseKeyException extends IllegalStateException {

  public DatabaseKeyException(String message) {
    super(message);
  }

  public DatabaseKeyException(String message, Throwable cause) {
    super(message, cause);
  }
}
