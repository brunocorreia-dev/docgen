package io.github.brunocorreiadev.docgen.backend.agents;

/**
 * What an agent is allowed to do. The capabilities of an agent decide which tools it is offered and
 * which of its tool calls run: a tool call outside them is refused, whoever asked the model for it.
 */
public enum AgentCapability {
  /** Decides which agent works next. No model is involved (D-38). */
  COORDINATE_TASKS,
  /** Lists and reads the files the file guardian allows. */
  READ_FILES,
  /** Searches the project's snippets. */
  SEARCH_CODE,
  /** Searches the active notes of the memory. */
  SEARCH_MEMORY,
  /** Submits a plan, which then waits for the user's approval. */
  PROPOSE_PLAN,
  /** Proposes changes to files, which wait for the user's approval. Never writes one itself. */
  PROPOSE_CHANGES,
  /** Asks for a command the user declared, by its name. */
  RUN_COMMANDS,
  /** Reports findings about what was changed. The verdict is not its own: DocGen computes it. */
  REVIEW_CHANGES,
  /** Explains a failed verification and proposes a correction, which waits for the user. */
  DIAGNOSE_FAILURES,
  /** Proposes notes for the memory, which nobody finds before the user approves them. */
  PROPOSE_NOTES
}
