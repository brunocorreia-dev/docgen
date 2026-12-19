package io.github.brunocorreiadev.docgen.backend.audit;

/** Who caused a transition or an action. Stored as text in the database. */
public enum Actor {
  /** The person using DocGen, through the CLI, the API or the GUI. */
  USER,
  /** The Core itself: startup recovery, limits, timeouts. */
  SYSTEM,
  /** An agent of the Agent Engine, acting inside the limits the Core enforces. */
  AGENT
}
