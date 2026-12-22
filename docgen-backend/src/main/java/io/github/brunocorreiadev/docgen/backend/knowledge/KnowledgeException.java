package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.Objects;

/** A request the Knowledge Engine refused, with a reason clients can act on. */
public final class KnowledgeException extends RuntimeException {

  /** Stable reasons: each interface maps them to its own codes and texts. */
  public enum Reason {
    /** The repository cannot be read now and nothing about it was stored before. */
    REPOSITORY_UNAVAILABLE,
    /** No module of the project has that manifest. */
    MODULE_NOT_FOUND,
    /** A search without words, or with limits out of range. */
    INVALID_QUERY
  }

  private final Reason reason;

  KnowledgeException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
