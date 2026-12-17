package io.github.brunocorreiadev.docgen.backend.documents;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * A version written into the repository.
 *
 * @param path the file written
 * @param kept the version that now holds the content the file had before, when that content was not
 *     yet a version of the document (ADR 0010)
 */
public record ApplyResult(Path path, Optional<DocumentVersionInfo> kept) {

  public ApplyResult {
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(kept, "kept");
  }
}
