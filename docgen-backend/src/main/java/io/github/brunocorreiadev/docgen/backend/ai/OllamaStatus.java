package io.github.brunocorreiadev.docgen.backend.ai;

/**
 * Whether the local Ollama answers (D-17: DocGen detects it, never installs it).
 *
 * @param version reported by Ollama, when available
 * @param detail why it is not available, when it is not
 */
public record OllamaStatus(State state, String provider, String version, String detail) {

  public enum State {
    AVAILABLE,
    /** The engine runs but Ollama does not answer: show the installation instructions. */
    UNAVAILABLE,
    /** The engine itself is not running, so Ollama cannot be checked. */
    ENGINE_UNAVAILABLE
  }

  public boolean available() {
    return state == State.AVAILABLE;
  }
}
