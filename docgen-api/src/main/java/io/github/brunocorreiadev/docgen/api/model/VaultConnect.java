package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.brunocorreiadev.docgen.backend.memory.VaultConnection;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The {@code VaultConnect} schema. What the path must be (absolute, an existing folder, not a
 * system or DocGen folder) and what an included folder must be (a plain folder of the vault,
 * outside {@code DocGen/}) is checked by the Core.
 *
 * <p>An absent field is left out of the JSON this record writes: the schema has no null for it, and
 * the CLI sends this record to the server in client mode.
 *
 * @param includedFolders folders outside {@code DocGen/} to read, never written (D-40); null or
 *     empty to read only {@code DocGen/}
 * @param exportInternalNotes whether the notes kept in DocGen's encrypted database move to the
 *     vault, where they are plain files: only on the user's explicit choice
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VaultConnect(
    @NotNull @Size(min = 1, max = 4096) String path,
    @Size(max = 20) List<@NotNull @Size(min = 1, max = 500) String> includedFolders,
    Boolean exportInternalNotes) {

  public VaultConnection connection() {
    return new VaultConnection(
        path,
        includedFolders == null ? List.of() : includedFolders,
        Boolean.TRUE.equals(exportInternalNotes));
  }
}
