package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The invariants V7 keeps in the database itself (D-45): a proposal never sits in a vault, a note
 * DocGen does not manage is never internal, and a revision always says what it was based on.
 */
class MemorySchemaTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static JdbcTemplate jdbc;
  private static UUID vault;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    jdbc = backend.bean(JdbcTemplate.class);
    vault = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO memory_source (id, kind, location, connected_at)"
            + " VALUES (?, 'VAULT', '/vault', CURRENT_TIMESTAMP)",
        vault);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void validNotesAreAccepted() {
    assertThat(note("INTERNAL", "ACTIVE", true, "USER", null, null)).isNotNull();
    assertThat(note("INTERNAL", "PROPOSED", true, "AGENT", null, null)).isNotNull();
    assertThat(note("VAULT", "ACTIVE", true, "USER", "DocGen/Global/a.md", null)).isNotNull();
    assertThat(note("VAULT", "ACTIVE", false, "EXTERNAL", "DocGen/mine.md", null)).isNotNull();
  }

  @Test
  void aProposalLivesInTheDatabaseUntilItIsApproved() {
    refused(() -> note("VAULT", "PROPOSED", true, "AGENT", "DocGen/Global/p.md", null));
  }

  @Test
  void aNoteDocGenDoesNotManageComesFromAFile() {
    refused(() -> note("INTERNAL", "ACTIVE", false, "EXTERNAL", null, null));
    refused(() -> note("VAULT", "ACTIVE", false, "USER", "DocGen/x.md", null));
    refused(() -> note("INTERNAL", "ACTIVE", true, "EXTERNAL", null, null));
  }

  @Test
  void aFileNoteSaysWhereItIsAndAnInternalOneDoesNot() {
    refused(() -> note("VAULT", "ACTIVE", true, "USER", null, null));
    refused(() -> note("INTERNAL", "ACTIVE", true, "USER", "DocGen/x.md", null));
  }

  @Test
  void twoNotesCannotShareAFile() {
    note("VAULT", "ACTIVE", true, "USER", "DocGen/Global/same.md", null);

    refused(() -> note("VAULT", "ACTIVE", false, "EXTERNAL", "DocGen/Global/same.md", null));
  }

  @Test
  void aRevisionIsAProposalBasedOnAKnownBody() {
    UUID target = note("INTERNAL", "ACTIVE", true, "USER", null, null);

    refused(() -> note("INTERNAL", "ACTIVE", true, "AGENT", null, target));
    UUID revision = note("INTERNAL", "PROPOSED", true, "AGENT", null, target);
    assertThat(revision).isNotNull();

    // The revision goes with the note it would change.
    jdbc.update("DELETE FROM memory_note WHERE id = ?", target);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM memory_note WHERE id = ?", Integer.class, revision))
        .isZero();
  }

  @Test
  void disconnectingTheVaultForgetsItsFoldersAndNotes() {
    UUID other = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO memory_source (id, kind, location, connected_at)"
            + " VALUES (?, 'VAULT', '/other', CURRENT_TIMESTAMP)",
        other);
    UUID folder = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO memory_source (id, kind, location, vault_id, connected_at)"
            + " VALUES (?, 'FOLDER', 'Notes', ?, CURRENT_TIMESTAMP)",
        folder,
        other);
    UUID id = UUID.randomUUID();
    insert(id, "FOLDER", folder, "ACTIVE", false, "EXTERNAL", "Notes/a.md", null);
    jdbc.update(
        "INSERT INTO memory_index_term (term, note_id, frequency) VALUES ('jwt', ?, 2)", id);

    jdbc.update("DELETE FROM memory_source WHERE id = ?", other);

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM memory_source WHERE id = ?", Integer.class, folder))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM memory_index_term WHERE note_id = ?", Integer.class, id))
        .isZero();
  }

  @Test
  void aFolderBelongsToAVault() {
    refused(() ->
        jdbc.update(
            "INSERT INTO memory_source (id, kind, location, connected_at)"
                + " VALUES (?, 'FOLDER', 'Notes', CURRENT_TIMESTAMP)",
            UUID.randomUUID()));
  }

  private static UUID note(
      String store, String state, boolean managed, String origin, String path, UUID revisionOf) {
    UUID id = UUID.randomUUID();
    insert(id, store, path == null ? null : vault, state, managed, origin, path, revisionOf);
    return id;
  }

  private static void insert(
      UUID id,
      String store,
      UUID source,
      String state,
      boolean managed,
      String origin,
      String path,
      UUID revisionOf) {
    boolean file = path != null;
    jdbc.update(
        "INSERT INTO memory_note (id, store, source_id, path, state, category, title, title_key,"
            + " body, origin, managed, written_hash, body_hash, file_hash, file_size,"
            + " file_modified, revision_of, base_hash, term_count, created_at, updated_at,"
            + " version) VALUES (?, ?, ?, ?, ?, ?, 't', 't', 'b', ?, ?, ?, ?, ?, ?, ?, ?, ?, 0,"
            + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
        id,
        store,
        source,
        path,
        state,
        managed ? "PREFERENCE" : null,
        origin,
        managed,
        managed ? "h".repeat(64) : null,
        "h".repeat(64),
        file ? "f".repeat(64) : null,
        file ? 10L : null,
        file ? java.sql.Timestamp.valueOf("2026-12-21 10:00:00") : null,
        revisionOf,
        revisionOf == null ? null : "h".repeat(64));
  }

  private static void refused(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOf(DataIntegrityViolationException.class);
  }
}
