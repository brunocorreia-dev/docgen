package io.github.brunocorreiadev.docgen.backend.engine;

/**
 * What the application knows about the engine process.
 *
 * @param state current state
 * @param detail human-readable reason for {@code NOT_CONFIGURED}, {@code RESTARTING} and {@code
 *     FAILED}; never contains the token
 * @param engineVersion version reported by the handshake, when available
 */
public record EngineStatus(State state, String detail, String engineVersion) {

  public enum State {
    /** No engine command or packaged engine was found. */
    NOT_CONFIGURED,
    /** Not started yet, or stopped by the application. */
    STOPPED,
    STARTING,
    AVAILABLE,
    /** Exited unexpectedly; a restart is scheduled. */
    RESTARTING,
    /** Could not start, or exited too often: AI features stay off until the next start. */
    FAILED
  }

  static EngineStatus of(State state, String detail) {
    return new EngineStatus(state, detail, null);
  }

  public boolean available() {
    return state == State.AVAILABLE;
  }
}
