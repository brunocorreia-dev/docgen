package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A request to connect a vault, or to change the folders of the connected one.
 *
 * @param path absolute path of the vault's folder
 * @param includedFolders folders of the vault outside {@code DocGen/} to read, relative to the
 *     vault; empty to read only {@code DocGen/} (D-40)
 * @param exportInternalNotes whether the notes kept in the database move to the vault. They are
 *     encrypted in the database and will not be in the vault, so this is the user's explicit choice
 *     (D-39, D-45 item 9)
 */
public record VaultConnection(
    String path, List<String> includedFolders, boolean exportInternalNotes) {

  public VaultConnection {
    // A null item is refused by the service with a clear reason, not here with a bare exception.
    includedFolders =
        includedFolders == null
            ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(includedFolders));
  }
}
