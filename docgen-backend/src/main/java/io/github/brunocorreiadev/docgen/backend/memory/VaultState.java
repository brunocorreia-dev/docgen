package io.github.brunocorreiadev.docgen.backend.memory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The connected vault, as {@code memory_source} records it.
 *
 * @param root the vault's real path when it was connected
 * @param folders the folders outside {@code DocGen/} the user opted into, read-only (D-40)
 * @param syncedAt end of the last complete scan; null before the first
 */
record VaultState(UUID id, Path root, Instant connectedAt, Instant syncedAt, List<Folder> folders) {

  VaultState {
    folders = List.copyOf(folders);
  }

  /** A folder the user opted into. {@code location} is relative to the vault, '/'-separated. */
  record Folder(UUID id, String location) {}

  /** {@code <vault>/DocGen}. */
  Path namespace() {
    return root.resolve(NoteFiles.NAMESPACE);
  }
}
