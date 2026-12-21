package io.github.brunocorreiadev.docgen.backend.memory;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The rows of {@code memory_source}: at most one vault and its opted-in folders. Plain SQL, as for
 * the index: there is no behaviour on these rows worth an entity. The caller holds the memory's
 * lock and transaction.
 */
@Component
class MemorySources {

  private final JdbcTemplate jdbc;

  MemorySources(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  Optional<VaultState> vault() {
    List<VaultState> vaults =
        jdbc.query(
            "SELECT id, location, connected_at, synced_at FROM memory_source WHERE kind = 'VAULT'",
            (rs, row) ->
                new VaultState(
                    rs.getObject(1, UUID.class),
                    Path.of(rs.getString(2)),
                    rs.getObject(3, Timestamp.class).toInstant(),
                    instant(rs.getObject(4, Timestamp.class)),
                    folders(rs.getObject(1, UUID.class))));
    return vaults.stream().findFirst();
  }

  UUID addVault(Path root, Instant now) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO memory_source (id, kind, location, connected_at) VALUES (?, 'VAULT', ?, ?)",
        id,
        root.toString(),
        Timestamp.from(now));
    return id;
  }

  /** Replaces the vault's folders; the notes found in a folder no longer listed go with it. */
  void replaceFolders(UUID vault, List<String> locations, Instant now) {
    List<VaultState.Folder> current = folders(vault);
    for (VaultState.Folder folder : current) {
      if (!locations.contains(folder.location())) {
        jdbc.update("DELETE FROM memory_source WHERE id = ?", folder.id());
      }
    }
    for (String location : locations) {
      if (current.stream().noneMatch(f -> f.location().equals(location))) {
        jdbc.update(
            "INSERT INTO memory_source (id, kind, location, vault_id, connected_at)"
                + " VALUES (?, 'FOLDER', ?, ?, ?)",
            UUID.randomUUID(),
            location,
            vault,
            Timestamp.from(now));
      }
    }
  }

  /** Forgets the vault, its folders and every note found in them (the files stay). */
  void removeVault(UUID vault) {
    jdbc.update("DELETE FROM memory_source WHERE id = ?", vault);
  }

  void synced(UUID vault, Instant at) {
    jdbc.update("UPDATE memory_source SET synced_at = ? WHERE id = ?", Timestamp.from(at), vault);
  }

  private List<VaultState.Folder> folders(UUID vault) {
    return jdbc.query(
        "SELECT id, location FROM memory_source WHERE vault_id = ? ORDER BY location",
        (rs, row) -> new VaultState.Folder(rs.getObject(1, UUID.class), rs.getString(2)),
        vault);
  }

  private static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }
}
