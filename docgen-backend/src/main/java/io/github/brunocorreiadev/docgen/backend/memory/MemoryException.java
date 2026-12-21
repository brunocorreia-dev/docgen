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

  private final Reason reason;
  private final List<UUID> noteIds;

  MemoryException(Reason reason, String detail) {
    this(reason, detail, List.of());
  }

  MemoryException(Reason reason, String detail, List<UUID> noteIds) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.noteIds = List.copyOf(noteIds);
  }

  static MemoryException notFound(UUID id) {
    return new MemoryException(Reason.NOTE_NOT_FOUND, String.valueOf(id));
  }

  static MemoryException invalid(String detail) {
    return new MemoryException(Reason.INVALID_INPUT, detail);
  }

  public Reason reason() {
    return reason;
  }

  /** For {@link Reason#NOTE_EXISTS}: the note that already exists. Empty otherwise. */
  public List<UUID> noteIds() {
    return noteIds;
  }
}
