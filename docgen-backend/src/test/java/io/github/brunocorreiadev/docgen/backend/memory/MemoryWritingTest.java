package io.github.brunocorreiadev.docgen.backend.memory;

import static io.github.brunocorreiadev.docgen.backend.memory.MemoryServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException.Reason;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskWorkflow;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Controlled writing (D-45, 4 and 5): the user writes against the version they read, agents write
 * directly only in the automatic categories (SESSION by default) and propose everything else.
 */
class MemoryWritingTest {

  private static final String STALE = "0".repeat(64);

  @TempDir static Path temp;

  private static BackendContext backend;
  private static MemoryService memory;
  private static ProjectService projects;
  private static TaskService tasks;
  private static AuditService audit;
  private static int counter;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    memory = backend.bean(MemoryService.class);
    projects = backend.bean(ProjectService.class);
    tasks = backend.bean(TaskService.class);
    audit = backend.bean(AuditService.class);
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

  // --- the user ---------------------------------------------------------------------------------

  @Test
  void theUserChangesANoteAgainstTheVersionTheyRead() throws IOException {
    UUID project = newProject("Edits");
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.STACK, project, "Runtime", "Java 21."));
    String read = note.info().contentHash();

    NoteDetail changed = memory.update(note.info().id(), new NoteUpdate(null, "Java 25.", read));

    assertThat(changed.body()).isEqualTo("Java 25.");
    assertThat(changed.info().title()).isEqualTo("Runtime");
    assertThat(changed.info().contentHash()).isNotEqualTo(read);
    refused(
        () -> memory.update(note.info().id(), new NoteUpdate(null, "Java 17.", read)),
        Reason.NOTE_CONFLICT);
    assertThat(memory.get(note.info().id()).body()).isEqualTo("Java 25.");
    assertThat(actions(project)).contains("MEMORY_NOTE_UPDATED");
  }

  @Test
  void anUpdateIsCheckedLikeAnyWrite() throws IOException {
    UUID project = newProject("Checks");
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.OBJECTIVE, project, "Ship B5", "Memory."));
    memory.create(new NoteContent(MemoryCategory.OBJECTIVE, project, "Ship B6", "Knowledge."));
    UUID id = note.info().id();
    String hash = note.info().contentHash();

    refused(() -> memory.update(id, new NoteUpdate(null, null, hash)), Reason.INVALID_INPUT);
    refused(() -> memory.update(id, new NoteUpdate("T", null, null)), Reason.INVALID_INPUT);
    refused(() -> memory.update(id, new NoteUpdate("T", null, "abc")), Reason.INVALID_INPUT);
    refused(() -> memory.update(id, new NoteUpdate(" ", null, hash)), Reason.INVALID_INPUT);
    refused(() -> memory.update(id, new NoteUpdate("ship  b6!", null, hash)), Reason.NOTE_EXISTS);
    refused(
        () -> memory.update(UUID.randomUUID(), new NoteUpdate("T", null, hash)),
        Reason.NOTE_NOT_FOUND);
    assertThat(memory.update(id, new NoteUpdate("Ship B5", "Memory.", hash)).info().updatedAt())
        .as("a change that changes nothing writes nothing")
        .isEqualTo(note.info().updatedAt());
  }

  @Test
  void anEditKeepsANoteWhereItIs() throws IOException {
    NoteDetail internal =
        memory.create(new NoteContent(MemoryCategory.PRINCIPLE, null, "Kept here", "In H2."));
    memory.connect(new VaultConnection(newVault().toString(), List.of(), false));

    NoteDetail edited =
        memory.update(
            internal.info().id(),
            new NoteUpdate(null, "Still in H2.", internal.info().contentHash()));

    assertThat(edited.info().store())
        .as("an edit does not export a note without the user's consent (D-45, 9)")
        .isEqualTo(NoteStore.INTERNAL);
  }

  @Test
  void aChangeMadeInObsidianWinsOverAnUpdateMadeOnTheOldText() throws IOException {
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.CONVENTION, null, "Reviews", "One approver."));
    Path file = vault.resolve(note.info().path());
    Files.writeString(
        file,
        Files.readString(file)
            .replace("docgen_managed: true\n", "docgen_managed: true\ntags: [team]\n")
            .replace("One approver.", "Two approvers."));

    refused(
        () ->
            memory.update(
                note.info().id(), new NoteUpdate(null, "No approver.", note.info().contentHash())),
        Reason.NOTE_CONFLICT);

    NoteDetail current = memory.get(note.info().id());
    assertThat(Files.readString(file)).contains("Two approvers.");
    assertThat(current.body())
        .as("the conflict made DocGen read the vault: the user's text is what a read shows")
        .isEqualTo("Two approvers.");
    assertThat(current.info().editedOutside()).isTrue();

    NoteDetail updated =
        memory.update(
            note.info().id(),
            new NoteUpdate(
                null, "Two approvers, one of them senior.", current.info().contentHash()));

    assertThat(updated.info().editedOutside()).isFalse();
    assertThat(Files.readString(file))
        .contains("tags: [team]\n")
        .endsWith("---\nTwo approvers, one of them senior.");
  }

  @Test
  void notesWrittenOutsideDocGenAndProposalsAreNotUpdated() throws IOException {
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    Files.writeString(vault.resolve("DocGen/Global/Mine.md"), "My own words.");
    memory.sync();
    NoteInfo mine =
        memory.list(new NoteQuery(null, null, null, null, 50, null)).items().stream()
            .filter(n -> "DocGen/Global/Mine.md".equals(n.path()))
            .findFirst()
            .orElseThrow();
    NoteDetail proposal =
        memory.agentWrite(new NoteContent(MemoryCategory.PREFERENCE, null, "Dark", "Theme."), null);

    refused(
        () -> memory.update(mine.id(), new NoteUpdate(null, "Edited.", mine.contentHash())),
        Reason.NOTE_READ_ONLY);
    refused(
        () ->
            memory.update(
                proposal.info().id(), new NoteUpdate(null, "x", proposal.info().contentHash())),
        Reason.INVALID_STATE);
    refused(
        () ->
            memory.agentRevise(
                mine.id(), new NoteUpdate(null, "Edited.", mine.contentHash()), null),
        Reason.NOTE_READ_ONLY);
    assertThat(Files.readString(vault.resolve("DocGen/Global/Mine.md"))).isEqualTo("My own words.");
    memory.reject(proposal.info().id());
  }

  // --- the agents -------------------------------------------------------------------------------

  @Test
  void aTaskHasOneReportWhichIsBroughtUpToDateButNeverOverTheUsersWords() throws IOException {
    UUID project = newProject("Reports");
    UUID task = tasks.create(project, "Add rate limiting").id();
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));

    NoteDetail report = report(project, task, "Interrupted.");
    NoteDetail again = report(project, task, "Completed.");

    assertThat(report.info().origin()).isEqualTo(NoteOrigin.TASK);
    assertThat(report.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(again.info().id()).isEqualTo(report.info().id());
    Path file = vault.resolve(again.info().path());
    assertThat(Files.readString(file))
        .contains("source: \"task:" + task + "\"\n")
        .endsWith("Completed.");

    Files.writeString(file, Files.readString(file).replace("Completed.", "Completed, by me."));
    memory.sync();
    assertThat(report(project, task, "Reviewed.").body()).isEqualTo("Completed, by me.");
    assertThat(Files.readString(file)).endsWith("Completed, by me.");
  }

  /** The same, when no scan saw the edit yet: the file is compared before it is written. */
  @Test
  void aReportTheUserIsEditingIsNotWrittenOver() throws IOException {
    UUID project = newProject("Edited report");
    UUID task = tasks.create(project, "Add rate limiting").id();
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    Path file = vault.resolve(report(project, task, "Completed.").info().path());

    memory.sync(); // Recent enough for the next write not to scan again.
    Files.writeString(file, Files.readString(file).replace("Completed.", "By me."));
    report(project, task, "Reviewed.");

    assertThat(Files.readString(file)).endsWith("By me.");
    memory.sync();
    assertThat(reports(task)).singleElement().matches(NoteInfo::editedOutside);
  }

  @Test
  void whatATaskLeavesIsKeptWithItsEndOrNotAtAll() throws Exception {
    UUID project = newProject("Endings");
    UUID task = tasks.create(project, "Add rate limiting").id();
    EventLog events = backend.bean(EventLog.class);
    TaskWorkflow workflow = backend.bean(TaskWorkflow.class);
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));

    // The cancellation gets in at the worst moment: after everything was recorded, before the end.
    long[] cancelled = new long[1];
    assertThatThrownBy(() ->
            memory.endOfTask(
                project,
                task,
                notes -> {
                  notes.report("Task 1: limits", "Completed.");
                  notes.write(
                      new NoteContent(MemoryCategory.DECISION, project, "Limits", "Ten a second."));
                  CompletableFuture.runAsync(() -> tasks.cancel(task)).join();
                  cancelled[0] = events.newest();
                  workflow.advance(task, TaskState.ANALYZING, null);
                }))
        .isInstanceOf(TaskException.class);

    assertThat(tasks.get(task).state()).isEqualTo(TaskState.CANCELLED);
    assertThat(reports(task)).isEmpty();
    assertThat(memory.agentNotes(task)).isEmpty();
    assertThat(vault.resolve("DocGen/Sessions")).isEmptyDirectory();
    assertThat(events.newest()).as("nobody was told of a note").isEqualTo(cancelled[0]);
    assertThat(actions(project)).noneMatch(action -> action.startsWith("MEMORY_NOTE"));
    // Nothing is left to come back, either: the title is free, and a scan finds no file.
    memory.sync();
    assertThat(report(project, task, "Cancelled.").body()).isEqualTo("Cancelled.");
  }

  @Test
  void aReportWaitsInTheDatabaseForAVaultThatCannotBeReached() throws IOException {
    UUID project = newProject("Unplugged");
    UUID task = tasks.create(project, "Add rate limiting").id();
    NoteDetail before =
        memory.create(new NoteContent(MemoryCategory.PRINCIPLE, null, "Older", "Not exported."));
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    Path away = vault.resolveSibling(vault.getFileName() + "-away");
    Files.move(vault, away);
    boolean[] waits = new boolean[1];
    try {
      memory.endOfTask(
          project,
          task,
          notes -> {
            notes.report("Task 1: limits", "Completed.");
            waits[0] = notes.vaultOutOfReach();
          });
      assertThat(waits[0]).isTrue();
      assertThat(reports(task))
          .singleElement()
          .extracting(NoteInfo::store)
          .isEqualTo(NoteStore.INTERNAL);
      assertThat(memory.search(MemorySearch.of("limits")).hits())
          .extracting(hit -> hit.note().taskId())
          .contains(task);
    } finally {
      Files.move(away, vault);
    }

    memory.sync();
    NoteInfo placed = reports(task).getFirst();
    assertThat(placed.store()).isEqualTo(NoteStore.VAULT);
    assertThat(Files.readString(vault.resolve(placed.path()))).endsWith("Completed.");
    memory.sync();
    assertThat(reports(task)).as("placed once").hasSize(1);
    assertThat(vault.resolve("DocGen/Sessions")).isDirectoryContaining("glob:**.md");
    assertThat(memory.get(before.info().id()).info().store())
        .as("a note from before the vault was never meant for it (D-45, 9)")
        .isEqualTo(NoteStore.INTERNAL);
  }

  /** DocGen may stop between the file and its row: the file is the report, not a copy of it. */
  @Test
  void aReportWrittenButNotRecordedIsFoundByTheScan() throws IOException {
    UUID project = newProject("Unrecorded");
    UUID task = tasks.create(project, "Add rate limiting").id();
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    NoteInfo written = report(project, task, "Completed.").info();
    backend
        .bean(JdbcTemplate.class)
        .update(
            "UPDATE memory_note SET store = 'INTERNAL', source_id = NULL, path = NULL,"
                + " file_hash = NULL, file_size = NULL, file_modified = NULL WHERE id = ?",
            written.id());

    memory.sync();

    List<NoteInfo> all = memory.list(new NoteQuery(project, null, null, null, 50, null)).items();
    assertThat(all).extracting(NoteInfo::id).containsExactly(written.id());
    assertThat(all.getFirst().path()).isEqualTo(written.path());
    assertThat(all.getFirst().store()).isEqualTo(NoteStore.VAULT);
    try (Stream<Path> files = Files.list(vault.resolve("DocGen/Sessions"))) {
      assertThat(files).hasSize(1);
    }
  }

  private static NoteDetail report(UUID project, UUID task, String body) {
    memory.endOfTask(project, task, notes -> notes.report("Task 1: limits", body));
    return memory.get(reports(task).getFirst().id());
  }

  private static List<NoteInfo> reports(UUID task) {
    return memory.list(new NoteQuery(null, null, null, null, 100, null)).items().stream()
        .filter(note -> task.equals(note.taskId()) && note.origin() == NoteOrigin.TASK)
        .toList();
  }

  @Test
  void aNoteWithTheSameTitleOrWordsIsFoundBeforeAnotherIsWritten() throws IOException {
    UUID project = newProject("Similar");
    UUID other = newProject("Elsewhere");
    UUID task = tasks.create(project, "Limit requests").id();
    NoteDetail known =
        memory.create(
            new NoteContent(
                MemoryCategory.DECISION,
                project,
                "Leaky limiter",
                "Requests are limited with a leaky limiter kept in Redis."));
    NoteDetail proposal =
        memory.agentWrite(
            new NoteContent(
                MemoryCategory.PROBLEM, project, "Clock skew", "Servers disagree about the time."),
            task);
    memory.endOfTask(
        project,
        task,
        notes -> notes.report("Task: limit", "The gateway answers 429 to noisy clients."));

    // Same title in another category, almost the same words, and a proposal nobody approved yet.
    assertThat(similar(MemoryCategory.CONTEXT, project, "leaky LIMITER!", "Something else."))
        .contains(known.info().id());
    assertThat(
            similar(
                MemoryCategory.DECISION,
                project,
                "Leaky limiter rules",
                "The requests are limited with a leaky limiter in Redis."))
        .contains(known.info().id());
    assertThat(
            similar(
                MemoryCategory.CONTEXT, project, "Time", "Servers disagree about the clock time."))
        .contains(proposal.info().id());

    assertThat(similar(MemoryCategory.DECISION, project, "Redis", "Redis also keeps sessions."))
        .as("one word in common is not the same note")
        .isEmpty();
    assertThat(
            similar(
                MemoryCategory.CONTEXT,
                project,
                "Noisy clients",
                "The gateway answers 429 to noisy clients."))
        .as("the report of a task is no reason to keep nothing of it")
        .isEmpty();
    assertThat(similar(MemoryCategory.DECISION, other, "Leaky limiter", "Requests are limited."))
        .as("another project's note")
        .isEmpty();
    assertThat(memory.agentNotes(task))
        .extracting(NoteInfo::id)
        .containsExactly(proposal.info().id());
  }

  @Test
  void whoeverFollowsTheEventsLearnsOfAChangeWithoutItsText() throws IOException {
    EventLog events = backend.bean(EventLog.class);
    UUID project = newProject("Followed");
    long before = events.newest();
    NoteDetail proposal =
        memory.agentWrite(
            new NoteContent(MemoryCategory.CONTEXT, project, "Hidden title", "Hidden body."), null);
    memory.approve(proposal.info().id());
    memory.connect(new VaultConnection(newVault().toString(), List.of(), false));

    List<EventRecord> seen = events.after(before, events.newest(), null, 50);
    assertThat(seen)
        .extracting(EventRecord::type)
        .containsExactly("memory.note_changed", "memory.note_changed", "memory.status_changed");
    assertThat(seen.get(0).payload()).contains("PROPOSED", proposal.info().id().toString());
    assertThat(seen.get(1).payload()).contains("APPROVED");
    assertThat(seen.toString()).doesNotContain("Hidden");
  }

  private static Optional<UUID> similar(
      MemoryCategory category, UUID project, String title, String body) {
    List<NoteInfo> found = new ArrayList<>();
    memory.endOfTask(
        project,
        tasks.create(project, "Compare").id(),
        notes ->
            notes.similar(new NoteContent(category, project, title, body)).ifPresent(found::add));
    return found.stream().map(NoteInfo::id).findFirst();
  }

  @Test
  void anAgentWritesSessionNotesDirectlyAndProposesTheRest() throws IOException {
    UUID project = newProject("Agents");
    UUID task = tasks.create(project, "Add rate limiting").id();
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));

    NoteDetail session =
        memory.agentWrite(
            new NoteContent(MemoryCategory.SESSION, project, "Rate limiting session", "Planned."),
            task);
    NoteDetail decision =
        memory.agentWrite(
            new NoteContent(
                MemoryCategory.DECISION, project, "Token bucket", "Use a token bucket."),
            task);

    assertThat(session.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(session.info().store()).isEqualTo(NoteStore.VAULT);
    assertThat(session.info().origin()).isEqualTo(NoteOrigin.AGENT);
    assertThat(session.info().taskId()).isEqualTo(task);
    assertThat(Files.readString(vault.resolve(session.info().path()))).contains("source: agent\n");

    assertThat(decision.info().state()).isEqualTo(NoteState.PROPOSED);
    assertThat(decision.info().store())
        .as("a proposal stays in the encrypted database, out of the vault")
        .isEqualTo(NoteStore.INTERNAL);
    assertThat(decision.info().path()).isNull();
    assertThat(vault.resolve("DocGen/Projects/agents/Decisions")).doesNotExist();
    assertThat(memory.search(MemorySearch.of("bucket")).hits())
        .as("a proposal is not part of the memory yet")
        .isEmpty();
    assertThat(
            memory.list(new NoteQuery(project, null, NoteState.PROPOSED, null, 10, null)).items())
        .extracting(NoteInfo::id)
        .containsExactly(decision.info().id());
    refused(
        () ->
            memory.agentWrite(
                new NoteContent(MemoryCategory.DECISION, project, "token  bucket", "Again."), task),
        Reason.NOTE_EXISTS);
    refused(
        () ->
            memory.agentWrite(
                new NoteContent(MemoryCategory.SESSION, project, "Other", "x"), UUID.randomUUID()),
        Reason.INVALID_INPUT);

    List<AuditEventInfo> trail = audit.forTask(task);
    assertThat(trail)
        .filteredOn(e -> e.action().startsWith("MEMORY_"))
        .extracting(AuditEventInfo::action, e -> e.actor().name())
        .containsExactly(
            tuple("MEMORY_NOTE_CREATED", "AGENT"), tuple("MEMORY_NOTE_PROPOSED", "AGENT"));
  }

  @Test
  void approvingAProposedNoteMakesItPartOfTheMemory() throws IOException {
    UUID project = newProject("Approve");
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    NoteDetail proposal =
        memory.agentWrite(
            new NoteContent(MemoryCategory.ARCHITECTURE, project, "Layers", "Hexagonal core."),
            null);

    NoteDetail approved = memory.approve(proposal.info().id());

    assertThat(approved.info().id()).isEqualTo(proposal.info().id());
    assertThat(approved.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(approved.info().store()).isEqualTo(NoteStore.VAULT);
    assertThat(approved.info().origin()).isEqualTo(NoteOrigin.AGENT);
    assertThat(vault.resolve("DocGen/Projects/approve/Layers.md")).exists();
    assertThat(memory.search(MemorySearch.of("hexagonal")).hits()).hasSize(1);
    assertThat(actions(project)).contains("MEMORY_PROPOSAL_APPROVED");
    refused(() -> memory.approve(approved.info().id()), Reason.INVALID_STATE);
    refused(() -> memory.reject(approved.info().id()), Reason.INVALID_STATE);
  }

  @Test
  void rejectingAProposalDeletesItAndTheAuditKeepsTheFact() throws IOException {
    UUID project = newProject("Reject");
    NoteDetail proposal =
        memory.agentWrite(
            new NoteContent(MemoryCategory.CONTEXT, project, "Guess", "A wrong guess."), null);

    memory.reject(proposal.info().id());

    refused(() -> memory.get(proposal.info().id()), Reason.NOTE_NOT_FOUND);
    AuditEventInfo event =
        audit.forProject(project).stream()
            .filter(e -> e.action().equals("MEMORY_PROPOSAL_REJECTED"))
            .findFirst()
            .orElseThrow();
    assertThat(event.actor().name()).isEqualTo("USER");
    assertThat(event.detail())
        .containsEntry("noteId", proposal.info().id().toString())
        .doesNotContainValue("A wrong guess.");
    assertThat(
            memory
                .agentWrite(
                    new NoteContent(MemoryCategory.CONTEXT, project, "Guess", "A better one."),
                    null)
                .info()
                .state())
        .as("once rejected, the title is free again")
        .isEqualTo(NoteState.PROPOSED);
  }

  @Test
  void anAgentsChangeToAUsersNoteIsAProposedRevision() throws IOException {
    UUID project = newProject("Revise");
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.DECISION, project, "Database", "H2."));
    Path file = vault.resolve(note.info().path());

    NoteDetail revision =
        memory.agentRevise(
            note.info().id(),
            new NoteUpdate(null, "H2, encrypted.", note.info().contentHash()),
            null);

    assertThat(revision.info().id()).isNotEqualTo(note.info().id());
    assertThat(revision.info().state()).isEqualTo(NoteState.PROPOSED);
    assertThat(revision.info().revisionOf()).isEqualTo(note.info().id());
    assertThat(memory.get(note.info().id()).body()).isEqualTo("H2.");
    assertThat(Files.readString(file)).endsWith("---\nH2.");

    NoteDetail approved = memory.approve(revision.info().id());

    assertThat(approved.info().id()).isEqualTo(note.info().id());
    assertThat(approved.body()).isEqualTo("H2, encrypted.");
    assertThat(approved.info().origin()).as("the note keeps its author").isEqualTo(NoteOrigin.USER);
    assertThat(Files.readString(file)).endsWith("---\nH2, encrypted.");
    refused(() -> memory.get(revision.info().id()), Reason.NOTE_NOT_FOUND);
    refused(
        () ->
            memory.agentRevise(
                note.info().id(), new NoteUpdate(null, "x", note.info().contentHash()), null),
        Reason.NOTE_CONFLICT);
  }

  @Test
  void aRevisionOfANoteThatChangedSinceCannotBeApproved() throws IOException {
    UUID project = newProject("Stale");
    NoteDetail note =
        memory.create(new NoteContent(MemoryCategory.STACK, project, "Build", "Maven."));
    NoteDetail revision =
        memory.agentRevise(
            note.info().id(), new NoteUpdate(null, "Maven 4.", note.info().contentHash()), null);
    memory.update(
        note.info().id(),
        new NoteUpdate(null, "Maven, wrapper pinned.", note.info().contentHash()));

    refused(() -> memory.approve(revision.info().id()), Reason.NOTE_CONFLICT);

    assertThat(memory.get(note.info().id()).body()).isEqualTo("Maven, wrapper pinned.");
    assertThat(memory.get(revision.info().id()).info().state()).isEqualTo(NoteState.PROPOSED);
    memory.reject(revision.info().id());
  }

  @Test
  void anAgentUpdatesASessionNoteUnlessTheUserChangedIt() throws IOException {
    UUID project = newProject("Sessions");
    Path vault = newVault();
    memory.connect(new VaultConnection(vault.toString(), List.of(), false));
    NoteDetail session =
        memory.agentWrite(
            new NoteContent(MemoryCategory.SESSION, project, "Monday", "Started."), null);
    Path file = vault.resolve(session.info().path());

    NoteDetail updated =
        memory.agentRevise(
            session.info().id(),
            new NoteUpdate(null, "Started. Tests pass.", session.info().contentHash()),
            null);

    assertThat(updated.info().id()).isEqualTo(session.info().id());
    assertThat(updated.info().state()).isEqualTo(NoteState.ACTIVE);
    assertThat(Files.readString(file)).endsWith("---\nStarted. Tests pass.");

    Files.writeString(
        file, Files.readString(file).replace("Tests pass.", "Tests pass. Note to self."));
    refused(
        () ->
            memory.agentRevise(
                session.info().id(),
                new NoteUpdate(null, "Done.", updated.info().contentHash()),
                null),
        Reason.NOTE_CONFLICT);
    NoteDetail reread = memory.get(session.info().id());
    assertThat(reread.info().editedOutside()).isTrue();

    NoteDetail proposal =
        memory.agentRevise(
            session.info().id(), new NoteUpdate(null, "Done.", reread.info().contentHash()), null);

    assertThat(proposal.info().state())
        .as("the user's change is never overwritten without their approval")
        .isEqualTo(NoteState.PROPOSED);
    assertThat(Files.readString(file)).endsWith("Tests pass. Note to self.");
    memory.reject(proposal.info().id());
  }

  // ---------------------------------------------------------------------------------------------

  private static List<String> actions(UUID project) {
    return audit.forProject(project).stream().map(AuditEventInfo::action).toList();
  }

  private static Path newVault() throws IOException {
    return Files.createDirectories(temp.resolve("vault-" + counter++)).toRealPath();
  }

  private static UUID newProject(String name) throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo-" + counter++));
    return projects.create(name, repository.toString()).id();
  }
}
