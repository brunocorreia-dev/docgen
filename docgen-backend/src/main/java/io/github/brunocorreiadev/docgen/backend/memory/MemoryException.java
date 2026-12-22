package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A memory request the Core refused, with a stable reason. The reasons map one to one to the
 * contract's error codes and to the CLI's exit codes.
 */
public final class MemoryException extends RuntimeException {

  /** Stable reasons. */
  public enum Reason {
    /** No note with this id. HTTP 404 {@code NOT_FOUND}. */
    NOTE_NOT_FOUND,
    /** A field is missing, too long or malformed. HTTP 400 {@code VALIDATION_FAILED}. */
    INVALID_INPUT,
    /**
     * A note with the same category, project and title exists. HTTP 409 {@code NOTE_EXISTS}; the
     * existing note is in {@link #noteIds()}.
     */
    NOTE_EXISTS,
    /** The note changed since the caller read it. HTTP 409 {@code NOTE_CONFLICT}. */
    NOTE_CONFLICT,
    /**
     * DocGen does not write this note: the user wrote it outside DocGen, or it is in a read-only
     * folder. HTTP 409 {@code NOTE_READ_ONLY}.
     */
    NOTE_READ_ONLY,
    /** The note's state does not allow the request. HTTP 409 {@code INVALID_STATE}. */
    INVALID_STATE,
    /** No vault is connected. HTTP 409 {@code VAULT_NOT_CONNECTED}. */
    VAULT_NOT_CONNECTED,
    /**
     * The vault cannot be read or written now (an unplugged disk, a changed permission). HTTP 409
     * {@code VAULT_UNAVAILABLE}.
     */
    VAULT_UNAVAILABLE,
    /** The path cannot be a vault or an included folder. HTTP 400 {@code VALIDATION_FAILED}. */
    INVALID_VAULT_PATH
  }

  /** The request field an {@code INVALID_VAULT_PATH} is about. */
  public enum Field {
    /** The vault's folder, or the {@code DocGen/} namespace in it. */
    PATH,
    /** One of the included folders. */
    INCLUDED_FOLDERS
  }

  private final Reason reason;
  private final List<UUID> noteIds;
  private final Field field;

  MemoryException(Reason reason, String detail) {
    this(reason, detail, List.of());
  }

  MemoryException(Reason reason, String detail, List<UUID> noteIds) {
    this(reason, detail, noteIds, null, null);
  }

  private MemoryException(
      Reason reason, String detail, List<UUID> noteIds, Field field, Throwable cause) {
    super(reason + ": " + detail, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.noteIds = List.copyOf(noteIds);
    this.field = field;
  }

  static MemoryException notFound(UUID id) {
    return new MemoryException(Reason.NOTE_NOT_FOUND, String.valueOf(id));
  }

  /**
   * A path the memory cannot use. {@code cause} is the file guardian's refusal of the vault's path,
   * when there is one: the API and the CLI word it as they word a refused repository path.
   */
  static MemoryException invalidPath(Field field, String detail, Throwable cause) {
    return new MemoryException(
        Reason.INVALID_VAULT_PATH, detail, List.of(), Objects.requireNonNull(field), cause);
  }

  static MemoryException invalid(String detail) {
    return new MemoryException(Reason.INVALID_INPUT, detail);
  }

  public Reason reason() {
    return reason;
  }

  /** For {@link Reason#INVALID_VAULT_PATH}: the field at fault. Null otherwise. */
  public Field field() {
    return field;
  }

  /** For {@link Reason#NOTE_EXISTS}: the note that already exists. Empty otherwise. */
  public List<UUID> noteIds() {
    return noteIds;
  }
}
