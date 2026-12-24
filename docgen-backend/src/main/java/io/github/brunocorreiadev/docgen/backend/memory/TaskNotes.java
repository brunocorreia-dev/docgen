package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.Optional;

/**
 * What a task leaves in the memory as it ends, all of it or nothing (D-49). Given to the work
 * passed to {@link MemoryService#endOfTask}, and of no use after it.
 */
public interface TaskNotes {

  /**
   * Records what the task did, written by the task flow and not by a model. A task has one report:
   * one it already has is brought up to date, unless the user changed it in the vault, which is
   * then kept.
   *
   * @throws MemoryException {@code NOTE_EXISTS} when another note has the same title
   */
  void report(String title, String body);

  /**
   * A note that already says what {@code content} would: one of the project with the same title, or
   * one with almost the same words. Asked before a new note is written, so that the user does not
   * approve the same knowledge twice (D-45).
   */
  Optional<NoteInfo> similar(NoteContent content);

  /**
   * Records a note for an agent, by the rules of {@link MemoryService#agentWrite}.
   *
   * @throws MemoryException {@code NOTE_EXISTS} as there
   */
  NoteInfo write(NoteContent content);

  /**
   * Whether something recorded here belongs in a vault that cannot be reached now. The database
   * keeps it, and the first scan that reaches the vault puts it there.
   */
  boolean vaultOutOfReach();
}
