package io.github.brunocorreiadev.docgen.backend.documents;

/** Where a document version came from. */
public enum VersionSource {
  /** Written by the model. */
  GENERATED,
  /** Edited by the user in DocGen. */
  EDITED,
  /** Read back from the repository after the user changed the file there (D-19). */
  IMPORTED
}
