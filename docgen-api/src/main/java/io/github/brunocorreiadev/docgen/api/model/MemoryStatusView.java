package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.MemoryStatus;
import java.util.List;
import java.util.Objects;

/**
 * The {@code MemoryStatus} schema.
 *
 * @param vault null while no vault is connected: the notes are kept in DocGen's database
 */
public record MemoryStatusView(VaultView vault, NoteCountsView notes) {

  public static MemoryStatusView of(MemoryStatus status) {
    MemoryStatus.Vault vault = status.vault();
    MemoryStatus.Counts counts = status.notes();
    return new MemoryStatusView(
        vault == null
            ? null
            : new VaultView(
                vault.path().toString(),
                vault.includedFolders(),
                vault.connectedAt().toString(),
                Objects.toString(vault.syncedAt(), null),
                vault.available()),
        new NoteCountsView(
            counts.active(),
            counts.proposed(),
            counts.internal(),
            counts.vault(),
            counts.folders()));
  }

  /**
   * The {@code Vault} schema.
   *
   * @param includedFolders folders outside {@code DocGen/} that DocGen reads and never writes
   * @param syncedAt end of the last complete scan; null before the first
   * @param available false when the vault's folder cannot be reached now: searches use the last
   *     scan, writes are refused with {@code VAULT_UNAVAILABLE}
   */
  public record VaultView(
      String path,
      List<String> includedFolders,
      String connectedAt,
      String syncedAt,
      boolean available) {}

  /** The {@code NoteCounts} schema. */
  public record NoteCountsView(
      long active, long proposed, long internal, long vault, long folders) {}
}
