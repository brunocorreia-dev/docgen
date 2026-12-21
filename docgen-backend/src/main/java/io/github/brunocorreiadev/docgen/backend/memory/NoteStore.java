package io.github.brunocorreiadev.docgen.backend.memory;

/** Where a note's content is kept (D-45). */
public enum NoteStore {
  /** In the encrypted database, when no vault is connected (D-39). */
  INTERNAL,
  /** In the {@code DocGen/} namespace of the connected vault. */
  VAULT,
  /** In a vault folder the user opted into: read, never written (D-40). */
  FOLDER
}
