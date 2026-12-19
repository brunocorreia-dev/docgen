package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.Size;

/**
 * The {@code ProjectUpdate} schema: only the fields to change. A field set to {@code null} counts
 * as absent (api-conventions §2), and at least one must be present.
 */
public record ProjectUpdate(@Size(min = 1, max = 100) String name, Boolean repositoryWriteAllowed) {

  public boolean isEmpty() {
    return name == null && repositoryWriteAllowed == null;
  }
}
