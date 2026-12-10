package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;

/** The engine answered with an error, or its answer broke the contract. */
public class EngineException extends RuntimeException {

  private final ErrorCode code;

  public EngineException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  public EngineException(ErrorCode code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  public ErrorCode code() {
    return code;
  }
}
