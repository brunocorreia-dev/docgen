package io.github.brunocorreiadev.docgen.backend.analysis;

import java.util.Objects;

/** A request about an analysis the Core refused, with a stable reason. */
public final class AnalysisException extends RuntimeException {

  public enum Reason {
    /** The project has no analysis with this id. HTTP 404 {@code NOT_FOUND}. */
    ANALYSIS_NOT_FOUND,
    /** No model was named and none is set. HTTP 409 {@code MODEL_NOT_CHOSEN}. */
    MODEL_NOT_CHOSEN,
    /** The model's name is malformed. HTTP 400 {@code VALIDATION_FAILED}. */
    INVALID_MODEL,
    /** The project's repository cannot be read. HTTP 409 {@code REPOSITORY_UNAVAILABLE}. */
    REPOSITORY_UNAVAILABLE,
    /** The project is being analyzed already. HTTP 409 {@code INVALID_STATE}. */
    ANALYSIS_RUNNING,
    /** The analysis to cancel is over. HTTP 409 {@code INVALID_STATE}. */
    ANALYSIS_OVER
  }

  private final Reason reason;

  AnalysisException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
