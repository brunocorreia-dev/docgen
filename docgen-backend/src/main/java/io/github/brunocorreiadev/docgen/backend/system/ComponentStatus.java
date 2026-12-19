package io.github.brunocorreiadev.docgen.backend.system;

import java.util.Objects;

/**
 * The state of one part of DocGen.
 *
 * @param detail a short reason or version for people, or null; never a secret or a stack trace
 */
public record ComponentStatus(Component component, State state, String detail) {

  public ComponentStatus {
    Objects.requireNonNull(component, "component");
    Objects.requireNonNull(state, "state");
  }

  /** The parts the status reports, with the names the API uses. */
  public enum Component {
    DATABASE("database"),
    KEY_VAULT("keyVault"),
    ENGINE("engine"),
    MODEL_PROVIDER("modelProvider"),
    MEMORY("memory");

    private final String id;

    Component(String id) {
      this.id = id;
    }

    /** Name in the API contract and in {@code --output json}. */
    public String id() {
      return id;
    }
  }

  public enum State {
    UP,
    DOWN,
    /** Works, with a reduced guarantee or capacity; the detail says which. */
    DEGRADED,
    /** Not configured or not in use; not a failure. */
    DISABLED
  }
}
