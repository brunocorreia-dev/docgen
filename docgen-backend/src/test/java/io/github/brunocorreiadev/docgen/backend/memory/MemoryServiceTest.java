package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/** Notes the user writes without a vault (D-39), on the real backend and its H2 database. */
class MemoryServiceTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static MemoryService memory;
  private static ProjectService projects;
  private static AuditService audit;
  private static JdbcTemplate jdbc;
  private static int repositories;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    memory = backend.bean(MemoryService.class);
    projects = backend.bean(ProjectService.class);
    audit = backend.bean(AuditService.class);
    jdbc = backend.bean(JdbcTemplate.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void aNoteTheUserWritesIsActiveAndKeptInTheDatabaseWithoutAVault() throws IOException {
    UUID project = newProject("Billing");

    NoteDetail note =
        memory.create(
            new NoteContent(
                MemoryCategory.DECISION, project, "  Use JWT  ", "Stateless tokens.\r\nWhy: ..."));

    NoteInfo info = note.info();
    assertThat(info.state()).isEqualTo(NoteState.ACTIVE);
    assertThat(info.store()).isEqualTo(NoteStore.INTERNAL);
    assertThat(info.origin()).isEqualTo(NoteOrigin.USER);
    assertThat(info.managed()).isTrue();
    assertThat(info.editedOutside()).isFalse();
    assertThat(info.path()).isNull();
    assertThat(info.title()).isEqualTo("Use JWT");
    assertThat(info.contentHash()).isEqualTo(NoteText.bodyHash("Stateless tokens.\nWhy: ..."));
    assertThat(note.body()).isEqualTo("Stateless tokens.\nWhy: ...");
    assertThat(memory.get(info.id())).isEqualTo(note);
  }

  @Test
  void theAuditRecordsWhichNoteChangedButNotItsText() throws IOException {
    UUID project = newProject("Audit");

    NoteDetail note =
        memory.create(
            new NoteContent(MemoryCategory.CONTEXT, project, "Secret plan", "Body to keep out"));

    AuditEventInfo event =
        audit.forProject(project).stream()
            .filter(e -> e.action().equals("MEMORY_NOTE_CREATED"))
            .findFirst()
            .orElseThrow();
    assertThat(event.detail())
        .containsEntry("noteId", note.info().id().toString())
        .containsEntry("category", "CONTEXT")
        .doesNotContainValue("Body to keep out")
        .doesNotContainValue("Secret plan");
  }

  @Test
  void eachCategoryKeepsItsProjectRule() throws IOException {
    UUID project = newProject("Rules");

    refused(
        () -> memory.create(new NoteContent(MemoryCategory.STACK, null, "Java", "21")),
        Reason.INVALID_INPUT);
    refused(
        () -> memory.create(new NoteContent(MemoryCategory.PRINCIPLE, project, "KISS", "Simple")),
        Reason.INVALID_INPUT);
    refused(() -> memory.create(new NoteContent(null, null, "x", "y")), Reason.INVALID_INPUT);

    // Operational notes may name a project or not.
    assertThat(memory.create(new NoteContent(MemoryCategory.PROBLEM, null, "Flaky CI", "429")))
        .isNotNull();
    assertThat(memory.create(new NoteContent(MemoryCategory.PROBLEM, project, "Flaky CI", "429")))
        .as("the same title in another scope is another note")
        .isNotNull();
  }

  @Test
  void aNoteAboutAnUnknownProjectIsRefused() {
    assertThatThrownBy(() ->
            memory.create(new NoteContent(MemoryCategory.STACK, UUID.randomUUID(), "Java", "21")))
        .isInstanceOf(WorkspaceException.class);
  }

  @Test
  void aSecondNoteWithTheSameKeyIsRefusedAndNamesTheFirst() throws IOException {
    UUID project = newProject("Dedup");
    NoteDetail first =
        memory.create(new NoteContent(MemoryCategory.DECISION, project, "Autenticação JWT", "v1"));

    assertThatThrownBy(() ->
            memory.create(
                new NoteContent(MemoryCategory.DECISION, project, "autenticacao  jwt!", "v2")))
        .isInstanceOfSatisfying(
            MemoryException.class,
            e -> {
              assertThat(e.reason()).isEqualTo(Reason.NOTE_EXISTS);
              assertThat(e.noteIds()).containsExactly(first.info().id());
            });

    // Same title, another category or another project: not the same note.
    memory.create(new NoteContent(MemoryCategory.ARCHITECTURE, project, "Autenticação JWT", "v"));
    memory.create(
        new NoteContent(MemoryCategory.DECISION, newProject("Other"), "Autenticação JWT", "v"));
  }

  @Test
  void theListPagesNewestFirstWithExactFilters() throws IOException {
    UUID project = newProject("Paging");
    List<UUID> created = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      created.add(
          memory
              .create(new NoteContent(MemoryCategory.PROGRESS, project, "Step " + i, "done " + i))
              .info()
              .id());
    }
    memory.create(new NoteContent(MemoryCategory.PROGRESS, null, "Global step", "not listed"));

    List<NoteInfo> seen = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      NotePage page =
          memory.list(new NoteQuery(project, MemoryCategory.PROGRESS, null, null, 2, cursor));
      seen.addAll(page.items());
      cursor = page.nextCursor();
      pages++;
    } while (cursor != null);

    assertThat(pages).isEqualTo(3);
    assertThat(seen).extracting(NoteInfo::id).containsExactlyInAnyOrderElementsOf(created);
    // Newest change first; the id orders notes changed in the same microsecond.
    assertThat(seen)
        .isSortedAccordingTo(
            Comparator.comparing(NoteInfo::updatedAt).thenComparing(NoteInfo::id).reversed());
    assertThat(
            memory.list(new NoteQuery(project, null, NoteState.PROPOSED, null, 10, null)).items())
        .isEmpty();
  }

  @Test
  void theStartOfAnIdFindsItsNoteInAnyLetterCase() {
    NoteInfo note =
        memory
            .create(new NoteContent(MemoryCategory.PRINCIPLE, null, "Short ids", "8 hex digits"))
            .info();
    String shortId = note.id().toString().substring(0, 8);

    assertThat(memory.findByIdPrefix(shortId, 5)).extracting(NoteInfo::id).contains(note.id());
    assertThat(memory.findByIdPrefix(shortId.toUpperCase(Locale.ROOT), 5))
        .extracting(NoteInfo::id)
        .contains(note.id());
    assertThat(memory.findByIdPrefix(note.id().toString(), 5))
        .extracting(NoteInfo::id)
        .containsExactly(note.id());
    // "%" and "_" would be LIKE wildcards: only hex digits and dashes are accepted.
    refused(() -> memory.findByIdPrefix("%", 5), Reason.INVALID_INPUT);
    refused(() -> memory.findByIdPrefix("", 5), Reason.INVALID_INPUT);
    refused(() -> memory.findByIdPrefix(null, 5), Reason.INVALID_INPUT);
  }

  @Test
  void aNoteThatDoesNotExistIsNotFound() {
    refused(() -> memory.get(UUID.randomUUID()), Reason.NOTE_NOT_FOUND);
  }

  @Test
  void removingAProjectRemovesItsInternalNotes() throws IOException {
    UUID project = newProject("Gone");
    UUID note =
        memory
            .create(new NoteContent(MemoryCategory.OBJECTIVE, project, "Ship B5", "Memory"))
            .info()
            .id();

    projects.remove(project);

    refused(() -> memory.get(note), Reason.NOTE_NOT_FOUND);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM memory_note WHERE project_id = ?", Integer.class, project))
        .isZero();
  }

  private static UUID newProject(String name) throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo-" + repositories++));
    return projects.create(name, repository.toString()).id();
  }

  static void refused(ThrowingCallable call, Reason reason) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            MemoryException.class, e -> assertThat(e.reason()).isEqualTo(reason));
  }
}
