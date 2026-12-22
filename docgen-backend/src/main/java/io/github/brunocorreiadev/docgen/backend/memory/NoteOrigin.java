package io.github.brunocorreiadev.docgen.backend.memory;

/** Who wrote a note: the {@code source} field of the frontmatter. */
public enum NoteOrigin {
  /** The person using DocGen, through the CLI, the API or the GUI. */
  USER,
  /** An agent, such as the Memory Agent summarizing what to keep (D-38). */
  AGENT,
  /** The task flow itself, such as the session report at the end of a task. */
  TASK,
  /** Found in the vault without DocGen's frontmatter: the user wrote it outside DocGen. */
  EXTERNAL
}
