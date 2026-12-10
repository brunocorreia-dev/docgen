package io.github.brunocorreiadev.docgen.backend.engine;

/** The engine is not running, not configured, or could not be reached. */
public class EngineUnavailableException extends RuntimeException {

  public EngineUnavailableException(String message) {
    super(message);
  }

  public EngineUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
