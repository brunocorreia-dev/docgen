package io.github.brunocorreiadev.docgen.backend.memory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * The state of the memory: the connected vault, if any, and how many notes there are.
 *
 * @param vault null while no vault is connected: notes are kept in the database (D-39)
 */
public record MemoryStatus(Vault vault, Counts notes) {

  /**
   * @param includedFolders folders outside {@code DocGen/} the user opted into, read-only (D-40)
   * @param syncedAt end of the last complete scan; null before the first
   * @param available false when the vault's folder cannot be reached now (an unplugged disk): the
   *     catalog still answers searches, writes are refused
   */
  public record Vault(
      Path path,
      List<String> includedFolders,
      Instant connectedAt,
      Instant syncedAt,
      boolean available) {

    public Vault {
      includedFolders = List.copyOf(includedFolders);
    }
  }

  /**
   * @param active notes in the memory, searched
   * @param proposed notes and revisions waiting for the user's approval, not searched
   * @param internal notes kept in the database
   * @param vault notes in the vault's {@code DocGen/} folder
   * @param folders notes in the included folders
   */
  public record Counts(long active, long proposed, long internal, long vault, long folders) {}
}
