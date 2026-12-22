package io.github.brunocorreiadev.docgen.backend.memory;

import static io.github.brunocorreiadev.docgen.backend.memory.MemoryServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException.Field;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException.Reason;
import io.github.brunocorreiadev.docgen.backend.platform.FileNames;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The memory with an Obsidian vault (target architecture §7.2–7.3, D-40, D-45), on the real backend
 * and real files: no Obsidian needed, as in use.
 */
class MemoryVaultTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static MemoryService memory;
  private static ProjectService projects;
  private static int counter;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"), "--docgen.memory.max-file-bytes=4096");
    memory = backend.bean(MemoryService.class);
    projects = backend.bean(ProjectService.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @AfterEach
  void disconnect() {
    if (memory.status().vault() != null) {
      memory.disconnect();
    }
  }

  @Test
  void connectingCreatesTheNamespaceAndNewNotesAreMarkdownFilesThere() throws IOException {
    Path vault = newVault();
    UUID project = newProject("Billing Service");

    VaultConnected connected = memory.connect(connection(vault));
    NoteDetail note =
        memory.create(
            new NoteContent(MemoryCategory.DECISION, project, "Use JWT", "Stateless tokens."));

    for (String folder : List.of("Global", "Projects", "Agents", "Sessions")) {
      assertThat(vault.resolve("DocGen").resolve(folder)).isDirectory();
    }
    assertThat(connected.status().vault().path()).isEqualTo(vault.toString());
    assertThat(connected.status().vault().available()).isTrue();
    assertThat(connected.exported()).isZero();
    NoteInfo info = note.info();
    assertThat(info.store()).isEqualTo(NoteStore.VAULT);
    assertThat(info.path()).isEqualTo("DocGen/Projects/billing-service/Decisions/Use JWT.md");
    String file = Files.readString(vault.resolve(info.path()));
    assertThat(file)
        .startsWith("---\ndocgen_id: " + info.id() + "\ntitle: \"Use JWT\"\ncategory: DECISION\n")
        .contains("project: " + project + "\nsource: user\n")
        .contains("docgen_hash: " + NoteText.bodyHash("Stateless tokens.") + "\n")
        .endsWith("docgen_managed: true\n---\nStateless tokens.");
    assertThat(memory.status().notes().vault()).isEqualTo(1);
  }

  @Test
  void anEditMadeInObsidianIsReadBackAndShownAsTheUsersChange() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.CONVENTION, null, "Commits", "Conventional."));
    Path file = vault.resolve(note.info().path());

    Files.writeString(
        file,
        Files.readString(file)
            .replace("docgen_managed: true\n", "docgen_managed: true\ntags:\n  - git\n")
            .replace("Conventional.", "Conventional, signed and squashed.")
            .replace("\n", "\r\n"));
    SyncReport report = memory.sync();

    NoteDetail read = memory.get(note.info().id());
    assertThat(report.updated()).isEqualTo(1);
    assertThat(report.added()).isZero();
    assertThat(read.body()).isEqualTo("Conventional, signed and squashed.");
    assertThat(read.info().editedOutside()).isTrue();
    assertThat(read.info().managed()).isTrue();
    assertThat(memory.search(MemorySearch.of("squashed")).hits())
        .extracting(h -> h.note().id())
        .containsExactly(note.info().id());
    assertThat(memory.search(MemorySearch.of("Conventional")).hits()).hasSize(1);
  }

  @Test
  void aNoteMovedInTheVaultKeepsItsIdentityAndACopyIsTheUsersNote() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.PREFERENCE, null, "Tabs", "Two spaces."));
    Path moved = Files.createDirectories(vault.resolve("DocGen/Global/Style")).resolve("Tabs.md");

    Files.move(vault.resolve(note.info().path()), moved);
    SyncReport afterMove = memory.sync();
    Files.copy(moved, vault.resolve("DocGen/Global/Tabs copy.md"));
    SyncReport afterCopy = memory.sync();

    assertThat(afterMove.removed()).isZero();
    assertThat(memory.get(note.info().id()).info().path()).isEqualTo("DocGen/Global/Style/Tabs.md");
    assertThat(afterCopy.added()).isEqualTo(1);
    NoteInfo copy =
        memory.list(new NoteQuery(null, null, null, null, 50, null)).items().stream()
            .filter(n -> "DocGen/Global/Tabs copy.md".equals(n.path()))
            .findFirst()
            .orElseThrow();
    assertThat(copy.id()).isNotEqualTo(note.info().id());
    assertThat(copy.managed()).isFalse();
    assertThat(copy.origin()).isEqualTo(NoteOrigin.EXTERNAL);
    assertThat(copy.category()).isNull();
    assertThat(copy.title()).isEqualTo("Tabs copy");
  }

  @Test
  void theUsersOwnNotesInDocGenAreIndexedWithTheProjectOfTheirFolder() throws IOException {
    Path vault = newVault();
    UUID project = newProject("Payments");
    memory.connect(connection(vault));

    Path ideas =
        Files.createDirectories(vault.resolve("DocGen/Projects/payments")).resolve("Ideas.md");
    Files.writeString(ideas, "---\ntags: [ideas]\n---\n# Ideas\nIdempotency keys for retries.");
    Files.writeString(vault.resolve("DocGen/Global/Loose.md"), "Loose thought about idempotency.");
    SyncReport report = memory.sync();

    assertThat(report.added()).isEqualTo(2);
    NoteInfo found =
        memory.list(new NoteQuery(project, null, null, null, 10, null)).items().getFirst();
    assertThat(found.title()).isEqualTo("Ideas");
    assertThat(found.projectId()).isEqualTo(project);
    assertThat(found.managed()).isFalse();
    assertThat(memory.get(found.id()).body()).isEqualTo("# Ideas\nIdempotency keys for retries.");
    assertThat(memory.search(new MemorySearch("idempotency", project, null, 10)).hits())
        .as("a project's search also finds notes about no project")
        .hasSize(2);
    Files.delete(ideas);
    assertThat(memory.sync().removed()).isEqualTo(1);
  }

  @Test
  void foldersOutsideDocGenAreReadOnlyWhenTheUserOptsIn() throws IOException {
    Path vault = newVault();
    Files.createDirectories(vault.resolve("Journal/2026"));
    Files.writeString(vault.resolve("Journal/2026/Monday.md"), "Kubernetes rollout went fine.");
    Files.createDirectories(vault.resolve("Private"));
    Files.writeString(vault.resolve("Private/Health.md"), "Kubernetes is not a disease.");

    memory.connect(connection(vault));
    assertThat(memory.search(MemorySearch.of("kubernetes")).hits())
        .as("nothing outside DocGen/ is read without the user's opt-in")
        .isEmpty();

    VaultConnected included =
        memory.connect(new VaultConnection(vault.toString(), List.of("Journal/"), false));

    assertThat(included.status().vault().includedFolders()).containsExactly("Journal");
    List<SearchResult.Hit> hits = memory.search(MemorySearch.of("kubernetes")).hits();
    assertThat(hits).hasSize(1);
    assertThat(hits.getFirst().note().store()).isEqualTo(NoteStore.FOLDER);
    assertThat(hits.getFirst().note().path()).isEqualTo("Journal/2026/Monday.md");
    assertThat(hits.getFirst().note().managed()).isFalse();
    assertThat(included.status().notes().folders()).isEqualTo(1);

    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    assertThat(memory.search(MemorySearch.of("kubernetes")).hits()).isEmpty();
  }

  @Test
  void disconnectingKeepsTheFilesAndConnectingAgainFindsTheSameNotes() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.PRINCIPLE, null, "Small steps", "One PR."));

    MemoryStatus disconnected = memory.disconnect();

    assertThat(disconnected.vault()).isNull();
    assertThat(vault.resolve(note.info().path())).exists();
    refused(() -> memory.get(note.info().id()), Reason.NOTE_NOT_FOUND);
    refused(memory::sync, Reason.VAULT_NOT_CONNECTED);
    refused(memory::disconnect, Reason.VAULT_NOT_CONNECTED);

    VaultConnected again = memory.connect(connection(vault));

    assertThat(again.sync().added()).isEqualTo(1);
    NoteDetail back = memory.get(note.info().id());
    assertThat(back.info().managed()).isTrue();
    assertThat(back.info().editedOutside()).isFalse();
    assertThat(back.info().title()).isEqualTo("Small steps");
    assertThat(back.info().origin()).isEqualTo(NoteOrigin.USER);
    assertThat(back.info().createdAt()).isEqualTo(note.info().createdAt());
    assertThat(back.body()).isEqualTo("One PR.");
  }

  @Test
  void notesInTheDatabaseMoveToTheVaultOnlyWithTheUsersConsent() throws IOException {
    NoteDetail internal =
        memory.create(new NoteContent(MemoryCategory.AGENT, null, "Reviewer tone", "Be direct."));
    Path vault = newVault();

    memory.connect(connection(vault));
    assertThat(memory.get(internal.info().id()).info().store()).isEqualTo(NoteStore.INTERNAL);
    memory.disconnect();
    VaultConnected exported =
        memory.connect(new VaultConnection(vault.toString(), List.of(), true));

    NoteInfo moved = memory.get(internal.info().id()).info();
    assertThat(exported.exported()).isGreaterThanOrEqualTo(1);
    assertThat(moved.store()).isEqualTo(NoteStore.VAULT);
    assertThat(moved.path()).isEqualTo("DocGen/Agents/Reviewer tone.md");
    assertThat(Files.readString(vault.resolve(moved.path()))).endsWith("---\nBe direct.");
  }

  @Test
  void aVaultThatCannotBeReachedAnswersFromTheCatalogButRefusesWrites() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    memory.create(new NoteContent(MemoryCategory.CONVENTION, null, "Branches", "Trunk based."));
    Path away = vault.resolveSibling(vault.getFileName() + "-away");

    Files.move(vault, away);
    try {
      MemoryStatus status = memory.status();

      assertThat(status.vault().available()).isFalse();
      assertThat(memory.search(MemorySearch.of("trunk")).hits()).hasSize(1);
      refused(
          () -> memory.create(new NoteContent(MemoryCategory.CONVENTION, null, "Tags", "SemVer.")),
          Reason.VAULT_UNAVAILABLE);
      refused(memory::sync, Reason.VAULT_UNAVAILABLE);
    } finally {
      Files.move(away, vault);
    }
    assertThat(memory.status().vault().available()).isTrue();
  }

  @Test
  void filesThatAreHiddenTooLargeOrNotTextAreNotRead() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    Path namespace = vault.resolve("DocGen");
    Files.createDirectories(namespace.resolve(".trash"));
    Files.writeString(namespace.resolve(".trash/Old.md"), "zebra");
    Files.writeString(namespace.resolve("Global/.hidden.md"), "zebra");
    Files.writeString(namespace.resolve("Global/Big.md"), "zebra ".repeat(1000));
    Files.write(
        namespace.resolve("Global/Latin1.md"),
        "zebra caf\u00e9".getBytes(StandardCharsets.ISO_8859_1));
    Files.writeString(namespace.resolve("Global/Picture.png"), "zebra");

    SyncReport report = memory.sync();

    assertThat(report.skipped()).isEqualTo(2);
    assertThat(report.added()).isZero();
    assertThat(memory.search(MemorySearch.of("zebra")).hits()).isEmpty();
  }

  @Test
  void connectingRefusesUnsafePathsAndFolders() throws IOException {
    Path vault = newVault();
    Files.createDirectories(vault.resolve("A/B"));
    Files.createDirectories(vault.resolve(".obsidian"));

    assertThatThrownBy(
            () -> memory.connect(new VaultConnection("relative/vault", List.of(), false)))
        .isInstanceOfSatisfying(
            MemoryException.class, e -> assertThat(e.field()).isEqualTo(Field.PATH))
        .hasCauseInstanceOf(RepositoryPathException.class);
    for (List<String> folders :
        List.of(
            List.of("../outside"),
            List.of(".obsidian"),
            List.of("DocGen/Global"),
            List.of("docgen"),
            List.of("Missing"),
            List.of("A", "A/B"),
            List.of(vault.resolve("A").toString()),
            Arrays.asList("A", null))) {
      refusedPath(
          () -> memory.connect(new VaultConnection(vault.toString(), folders, false)),
          Field.INCLUDED_FOLDERS);
    }
    assertThat(memory.status().vault()).as("nothing was connected").isNull();

    memory.connect(connection(vault));
    refused(() -> memory.connect(connection(newVault())), Reason.INVALID_STATE);
  }

  @Test
  void aDocGenFolderThatIsALinkIsRefused() throws IOException {
    Path vault = newVault();
    Path elsewhere = Files.createDirectories(temp.resolve("elsewhere-" + counter++));
    try {
      Files.createSymbolicLink(vault.resolve("DocGen"), elsewhere);
    } catch (UnsupportedOperationException | IOException e) {
      assumeThat(false).as("symbolic links not available: " + e).isTrue();
    }

    refusedPath(() -> memory.connect(connection(vault)), Field.PATH);
    assertThat(memory.status().vault()).isNull();
  }

  @Test
  void theProviderNeverOverwritesAFileTheUserChangedAndKeepsTheirProperties() throws IOException {
    Path vault = newVault();
    memory.connect(connection(vault));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.PROBLEM, null, "Flaky test", "Timing."));
    MarkdownVaultProvider provider = backend.bean(MarkdownVaultProvider.class);
    MemoryNoteRepository rows = backend.bean(MemoryNoteRepository.class);
    MemoryNote before = rows.findById(note.info().id()).orElseThrow();
    Path file = vault.resolve(note.info().path());

    Files.writeString(file, Files.readString(file).replace("Timing.", "Timing, fixed by a retry."));
    NoteDocument stale = NoteDocument.of(before, null);
    refused(() -> provider.write(stale, Placement.of(before)), Reason.NOTE_CONFLICT);
    assertThat(file).content().contains("fixed by a retry");

    Files.writeString(
        file,
        Files.readString(file)
            .replace("docgen_managed: true\n", "docgen_managed: true\naliases: [flaky]\n"));
    memory.sync();
    MemoryNote current = rows.findById(note.info().id()).orElseThrow();
    Placement placed = provider.write(NoteDocument.of(current, null), Placement.of(current));

    assertThat(placed.path()).isEqualTo(note.info().path());
    assertThat(file).content().contains("aliases: [flaky]\n---\nTiming, fixed by a retry.");
    assertThat(placed.file().sha256()).isEqualTo(AuthorizedWriter.sha256(Files.readAllBytes(file)));
  }

  // ---------------------------------------------------------------------------------------------

  /**
   * Accents in the vault's folder, an included folder, a file DocGen names and one the user named:
   * each is stored in the catalog as text and must lead back to the same file.
   */
  @Test
  void accentedNamesLeadBackToTheirFiles() throws IOException {
    assertThat(FileNames.unicode()).as("the tests run in a UTF-8 locale (parent POM)").isTrue();
    Path vault =
        Files.createDirectories(temp.resolve("Cofre de anotações-" + counter++)).toRealPath();
    Path written = Files.createDirectories(vault.resolve("Reuniões")).resolve("Sessão — 日本.md");
    Files.writeString(written, "Combinamos o cardápio.");

    VaultConnected connected =
        memory.connect(new VaultConnection(vault.toString(), List.of("Reuniões"), false));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.PRINCIPLE, null, "Decisão rápida", "Um."));
    memory.update(note.info().id(), new NoteUpdate(null, "Dois.", note.info().contentHash()));
    Files.writeString(written, "Combinamos o orçamento.");
    SyncReport report = memory.sync();

    assertThat(connected.status().vault().path()).isEqualTo(vault.toString());
    assertThat(connected.sync().added()).isEqualTo(1);
    assertThat(note.info().path()).isEqualTo("DocGen/Global/Decisão rápida.md");
    assertThat(Files.readString(vault.resolve(note.info().path()))).endsWith("---\nDois.");
    assertThat(report.updated()).isEqualTo(1);
    assertThat(report.removed()).isZero();
    assertThat(memory.search(MemorySearch.of("orcamento")).hits())
        .extracting(hit -> hit.note().title())
        .containsExactly("Sessão — 日本");
  }

  private static VaultConnection connection(Path vault) {
    return new VaultConnection(vault.toString(), List.of(), false);
  }

  private static Path newVault() throws IOException {
    return Files.createDirectories(temp.resolve("vault-" + counter++)).toRealPath();
  }

  private static UUID newProject(String name) throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo-" + counter++));
    return projects.create(name, repository.toString()).id();
  }

  /** An {@code INVALID_VAULT_PATH} that names the field the API reports it on. */
  private static void refusedPath(ThrowingCallable call, Field field) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            MemoryException.class,
            e -> {
              assertThat(e.reason()).isEqualTo(Reason.INVALID_VAULT_PATH);
              assertThat(e.field()).isEqualTo(field);
            });
  }
}
