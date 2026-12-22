package io.github.brunocorreiadev.docgen.backend.memory;

/** Whether a note is memory yet. */
public enum NoteState {
  /** Part of the memory: searched and given to the agents. */
  ACTIVE,
  /**
   * Written by an agent and waiting for the user's approval; never searched (controlled writing).
   */
  PROPOSED
}
