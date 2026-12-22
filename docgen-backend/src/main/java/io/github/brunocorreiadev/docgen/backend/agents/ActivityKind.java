package io.github.brunocorreiadev.docgen.backend.agents;

/** What a line of an agent's activity tells. */
public enum ActivityKind {
  /** The agent began a piece of work. */
  STARTED,
  /** It ended that work, well or not: the summary says how. */
  FINISHED,
  /** It asked for a tool; the outcome says what came of it. */
  TOOL
}
