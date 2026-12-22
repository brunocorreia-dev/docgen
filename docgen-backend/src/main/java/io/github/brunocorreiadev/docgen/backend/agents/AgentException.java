package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.Objects;

/** A request to the agents the Core refused, with a stable reason. */
public final class AgentException extends RuntimeException {

  public enum Reason {
    /** No model was named and none is set. HTTP 409 {@code MODEL_NOT_CHOSEN}. */
    MODEL_NOT_CHOSEN,
    /** The model's name is malformed. HTTP 400 {@code VALIDATION_FAILED}. */
    INVALID_MODEL
  }

  private final Reason reason;

  AgentException(Reason reason, String detail) {
    super(reason + ": " + detail);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
