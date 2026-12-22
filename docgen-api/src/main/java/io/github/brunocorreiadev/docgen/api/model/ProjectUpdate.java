package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Size;

/**
 * The {@code ProjectUpdate} schema: only the fields to change. A field set to {@code null} counts
 * as absent (api-conventions §2), and at least one must be present.
 *
 * <p>An absent field is left out of the JSON this record writes: the schema has no null for it, and
 * the CLI sends this record to the server in client mode.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectUpdate(@Size(min = 1, max = 100) String name, Boolean repositoryWriteAllowed) {

  /**
   * Not a field of the schema: without {@code @JsonIgnore} Jackson would write it as {@code
   * "empty"}, and the server refuses unknown fields.
   */
  @JsonIgnore
  public boolean isEmpty() {
    return name == null && repositoryWriteAllowed == null;
  }
}
