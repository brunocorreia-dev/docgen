package io.github.brunocorreiadev.docgen.backend.agents;

/** What came of a tool call. */
public enum ToolOutcome {
  SUCCEEDED,
  /** Not run: the agent may not use this tool, or no tool has this name. */
  REFUSED,
  /** Run, without a result: an unknown file, a search without words. */
  FAILED
}
