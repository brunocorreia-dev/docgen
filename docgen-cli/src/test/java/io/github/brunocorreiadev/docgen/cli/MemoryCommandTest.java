package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code docgen memory} on the real Core. One Core for the class; every test has its own project
 * and its own words, since global notes and the vault connection are shared. A test that connects a
 * vault disconnects it before it ends.
 */
class MemoryCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static MemoryService memory;
  private static int projects;

  @TempDir Path workspace;
  private Path repository;
  private String projectName;
  private UUID project;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    memory = core.service(MemoryService.class);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void newProject() throws Exception {
    projectName = "shop-" + projects++;
    repository = Files.createDirectories(workspace.resolve(projectName));
    project = core.service(ProjectService.class).create(projectName, repository.toString()).id();
  }

  /** Run from the workspace, which is not a project. */
  private CliRunner cli() {
    return new CliRunner(workspace).sharedCore(core);
  }

  /** Run from the project's repository, whose project is the default. */
  private CliRunner inRepository() {
    return new CliRunner(repository).sharedCore(core);
  }

  @Test
  void statusSaysWhereNotesAreKeptAndWhatIsWaiting() throws Exception {
    proposal(MemoryCategory.CONVENTION, null, "Status proposal", "Waiting.");

    Result status = cli().run("memory", "status");

    assertThat(status.exitCode()).isZero();
    assertThat(status.out())
        .contains("Vault:", "not connected", "Notes:", "waiting for approval", "Kept in:")
        .contains("docgen memory connect <vault-path>")
        .contains("Review them: docgen memory list --pending");

    JsonNode json = JSON.readTree(cli().run("memory", "status", "-o", "json").out());
    assertThat(json.get("vault").isNull()).isTrue();
    assertThat(json.get("notes").get("proposed").asInt()).isPositive();
  }

  @Test
  void addWritesForTheCurrentDirectorysProjectOrForNoProject() throws Exception {
    Result decision =
        inRepository()
            .run(
                "memory",
                "add",
                "--category",
                "decision",
                "--title",
                "Use records",
                "--body",
                "Immutable by default.");

    assertThat(decision.exitCode()).isZero();
    assertThat(decision.out())
        .contains("Wrote note", "Use records", "DECISION", projectName, "ACTIVE", "USER")
        .contains("Immutable by default.");
    UUID id = idAfter("Note:", decision.out());
    assertThat(memory.get(id).info().projectId()).isEqualTo(project);

    Result global =
        cli()
            .run(
                "memory",
                "add",
                "--category",
                "PREFERENCE",
                "--title",
                "Short methods",
                "--body",
                "Under twenty lines.");
    assertThat(global.exitCode()).isZero();
    assertThat(global.out()).containsPattern("Project:\\s+global");

    // A project category outside a project, and a global category given a project.
    Result outside =
        cli().run("memory", "add", "--category", "STACK", "--title", "Java", "--body", "21.");
    assertThat(outside.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(outside.err()).contains("not inside a registered project");
    Result globalWithProject =
        cli()
            .run(
                "memory",
                "add",
                "--category",
                "PREFERENCE",
                "--project",
                projectName,
                "--title",
                "Tabs",
                "--body",
                "Never.");
    assertThat(globalWithProject.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(globalWithProject.err()).contains("Invalid input");
  }

  @Test
  void theTextOfANoteIsCheckedBeforeAnythingIsWritten() throws Exception {
    long before = memory.status().notes().active();
    Path bom = workspace.resolve("bom.md");
    Files.write(
        bom,
        concat(
            new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
            "Ação em UTF-8.".getBytes(StandardCharsets.UTF_8)));
    Result fromFile = add("With a mark", "--body-file", bom.toString());
    assertThat(fromFile.exitCode()).isZero();
    assertThat(memory.get(idAfter("Note:", fromFile.out())).body()).isEqualTo("Ação em UTF-8.");

    Path latin1 = workspace.resolve("latin1.md");
    Files.write(latin1, "Ação".getBytes(StandardCharsets.ISO_8859_1));
    Result notUtf8 = add("Latin-1", "--body-file", latin1.toString());
    assertThat(notUtf8.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(notUtf8.err()).contains("is not UTF-8 text", "Save it as UTF-8");

    assertThat(add("Missing", "--body-file", "nowhere.md").err()).contains("Cannot read");
    assertThat(add("Empty", "--body", "").err()).contains("The text of the note is empty.");
    assertThat(add("x".repeat(NoteContent.MAX_TITLE_LENGTH + 1), "--body", "Fine.").err())
        .contains("The title is longer than " + NoteContent.MAX_TITLE_LENGTH);
    Path huge = workspace.resolve("huge.md");
    Files.writeString(huge, "x".repeat(NoteContent.MAX_BODY_LENGTH + 1));
    assertThat(add("Huge", "--body-file", huge.toString()).err())
        .contains("longer than " + NoteContent.MAX_BODY_LENGTH);
    // --body and --body-file exclude each other; one of them is required.
    assertThat(add("Both", "--body", "a", "--body-file", bom.toString()).exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(add("Neither").exitCode()).isEqualTo(ExitCodes.USAGE);

    assertThat(memory.status().notes().active()).isEqualTo(before + 1);
  }

  @Test
  void listShowsOnePageAtATimeAndTheProposalsOnRequest() throws Exception {
    memory.create(note(MemoryCategory.DECISION, "First decision"));
    memory.create(note(MemoryCategory.DECISION, "Second decision"));
    memory.create(note(MemoryCategory.DECISION, "Third decision"));
    UUID proposed = proposal(MemoryCategory.DECISION, project, "Proposed decision", "Maybe.");

    Result page = cli().run("memory", "list", "--project", projectName, "--limit", "2");

    assertThat(page.exitCode()).isZero();
    assertThat(page.out()).contains("ID", "CATEGORY", "STATE", "STORE", "UPDATED", "TITLE");
    Matcher cursor = Pattern.compile("--cursor (\\S+)").matcher(page.out());
    assertThat(cursor.find()).isTrue();
    Result next =
        cli()
            .run(
                "memory",
                "list",
                "--project",
                projectName,
                "--limit",
                "2",
                "--cursor",
                cursor.group(1));
    assertThat(next.exitCode()).isZero();
    assertThat(next.out()).doesNotContain("--cursor");
    List<String> titles = new ArrayList<>();
    for (String out : List.of(page.out(), next.out())) {
      for (String title :
          List.of("First decision", "Second decision", "Third decision", "Proposed decision")) {
        if (out.contains(title)) {
          titles.add(title);
        }
      }
    }
    assertThat(titles).hasSize(4).doesNotHaveDuplicates();

    Result pending = cli().run("memory", "list", "--project", projectName, "--pending");
    assertThat(pending.out()).contains(shortId(proposed), "PROPOSED").doesNotContain("Third");
    JsonNode active =
        JSON.readTree(
            cli()
                .run("memory", "list", "--project", projectName, "--state", "active", "-o", "json")
                .out());
    assertThat(active.get("items")).hasSize(3);

    assertThat(cli().run("memory", "list", "--pending", "--state", "ACTIVE").exitCode())
        .isEqualTo(ExitCodes.USAGE);
    assertThat(cli().run("memory", "list", "--limit", "0").err())
        .contains("--limit must be between 1 and");
  }

  @Test
  void showPrintsTheNoteAndTheNextCommand() throws Exception {
    NoteDetail active = memory.create(note(MemoryCategory.ARCHITECTURE, "Hexagonal core"));
    UUID proposed = proposal(MemoryCategory.CONTEXT, project, "A proposed context", "Context.");

    Result shown = cli().run("memory", "show", active.info().id().toString());
    assertThat(shown.exitCode()).isZero();
    assertThat(shown.out())
        .contains("Hexagonal core", "ARCHITECTURE", projectName + " (" + project + ")")
        .contains("Content hash:  " + active.info().contentHash())
        .contains("Change it: docgen memory edit " + shortId(active.info().id()));

    // By the start of its id, as the tables print it.
    Result proposal = cli().run("memory", "show", shortId(proposed));
    assertThat(proposal.exitCode()).isZero();
    assertThat(proposal.out())
        .contains("PROPOSED", "AGENT")
        .contains("Next: docgen memory approve " + shortId(proposed));

    Result missing = cli().run("memory", "show", UUID.randomUUID().toString());
    assertThat(missing.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(missing.err()).contains("No such note.", "docgen memory list");
    assertThat(cli().run("memory", "show", "abc").err()).contains("Not a note id: 'abc'.");
  }

  @Test
  void editAppliesAChangeOnlyToTheVersionItWasMadeFor() throws Exception {
    NoteDetail note = memory.create(note(MemoryCategory.OBJECTIVE, "Ship the CLI"));
    String id = note.info().id().toString();

    Result renamed = cli().run("memory", "edit", shortId(note.info().id()), "--title", "Ship it");
    assertThat(renamed.exitCode()).isZero();
    assertThat(renamed.out()).contains("Changed note", "Content hash:");
    assertThat(memory.get(note.info().id()).info().title()).isEqualTo("Ship it");
    // The content hash is the body's (contract: Note.contentHash): a new title keeps it.
    String read = memory.get(note.info().id()).info().contentHash();
    assertThat(read).isEqualTo(note.info().contentHash());

    JsonNode changed =
        JSON.readTree(
            cli()
                .run("memory", "edit", id, "--body", "Now.", "--base-hash", read, "-o", "json")
                .out());
    assertThat(changed.get("body").asString()).isEqualTo("Now.");
    assertThat(changed.get("contentHash").asString()).isNotEqualTo(read);

    // The hash read before that change no longer names the note's version.
    Result stale = cli().run("memory", "edit", id, "--body", "Later.", "--base-hash", read);
    assertThat(stale.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(stale.err()).contains("Not applied", "docgen memory show");
    assertThat(memory.get(note.info().id()).body()).isEqualTo("Now.");

    assertThat(cli().run("memory", "edit", id).err()).contains("Nothing to change.");
    assertThat(cli().run("memory", "edit", id, "--body", "x", "--base-hash", "abc").err())
        .contains("Not a content hash: 'abc'.");
  }

  @Test
  void approveAndRejectSettleAgentProposals() throws Exception {
    UUID kept = proposal(MemoryCategory.STACK, project, "Java 21", "Records and switch.");
    UUID dropped = proposal(MemoryCategory.STACK, project, "Kotlin", "Maybe later.");

    Result approved = cli().run("memory", "approve", kept.toString());
    assertThat(approved.exitCode()).isZero();
    assertThat(approved.out()).contains("Approved: note " + shortId(kept) + " is active (Java 21)");
    assertThat(memory.get(kept).info().state()).isEqualTo(NoteState.ACTIVE);
    Result again = cli().run("memory", "approve", kept.toString());
    assertThat(again.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(again.err()).contains("Not allowed now");

    // A script cannot answer the question; a person can say no.
    Result script = cli().run("memory", "reject", dropped.toString());
    assertThat(script.exitCode()).isEqualTo(ExitCodes.APPROVAL_REQUIRED);
    Result no = cli().terminal(false).run("memory", "reject", dropped.toString());
    assertThat(no.err()).contains("Not confirmed: nothing changed");
    assertThat(memory.get(dropped).info().state()).isEqualTo(NoteState.PROPOSED);

    List<String> questions = new ArrayList<>();
    Result yes =
        cli()
            .terminal(question -> {
              questions.add(question);
              return true;
            })
            .run("memory", "reject", shortId(dropped));
    assertThat(yes.exitCode()).isZero();
    assertThat(yes.out()).contains("Rejected proposal " + shortId(dropped));
    assertThat(questions).singleElement().asString().contains("Kotlin", "It is deleted.");
    assertThat(memory.findByIdPrefix(dropped.toString(), 1)).isEmpty();

    // An active note is refused before any question is asked.
    Result active =
        cli()
            .terminal(question -> {
              throw new AssertionError("asked: " + question);
            })
            .run("memory", "reject", kept.toString());
    assertThat(active.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(active.err()).contains("this note is not a proposal");
  }

  @Test
  void searchFindsActiveNotesBestMatchFirst() throws Exception {
    memory.create(
        new NoteContent(
            MemoryCategory.DECISION,
            project,
            "Quokka storage",
            "The quokka service keeps quokka files on disk."));
    memory.create(
        new NoteContent(
            MemoryCategory.PREFERENCE, null, "Quokka naming", "Name it after a quokka."));
    proposal(MemoryCategory.PROBLEM, null, "Wombat leak", "Only proposed: wombat.");

    Result found = cli().run("memory", "search", "quokka", "storage");
    assertThat(found.exitCode()).isZero();
    assertThat(found.out()).contains("DECISION  Quokka storage  (score ");
    assertThat(found.out().indexOf("Quokka storage"))
        .isLessThan(found.out().indexOf("Quokka naming"));

    JsonNode decisions =
        JSON.readTree(
            cli().run("memory", "search", "quokka", "--category", "DECISION", "-o", "json").out());
    assertThat(decisions.get("hits")).hasSize(1);

    assertThat(cli().run("memory", "search", "wombat").out()).contains("No active note matches.");
    assertThat(cli().run("memory", "search", " ").err()).contains("The search text is empty.");
    assertThat(cli().run("memory", "search", "quokka", "--limit", "51").exitCode())
        .isEqualTo(ExitCodes.USAGE);
  }

  @Test
  void aVaultIsConnectedReadAndDisconnectedWithItsFilesLeftAlone() throws Exception {
    Path vault = Files.createDirectories(workspace.resolve("vault"));
    Path ideas = Files.createDirectories(vault.resolve("Notes")).resolve("Ideas.md");
    Files.writeString(ideas, "# Ideas\n\nA pangolin index for the docs.\n");
    try {
      Result connected =
          cli().run("memory", "connect", vault.toString(), "--include-folder", "Notes");

      assertThat(connected.exitCode()).isZero();
      assertThat(connected.out())
          .contains("Connected the vault at " + vault.toRealPath())
          .contains("Read 1 file: 1 added, 0 updated, 0 removed, 0 skipped.")
          .containsPattern("Read-only:\\s+Notes");

      Result found = cli().run("memory", "search", "pangolin");
      assertThat(found.out()).contains("-  Ideas");
      UUID read = memory.search(searchFor("pangolin")).hits().get(0).note().id();
      Result shown = cli().run("memory", "show", read.toString());
      assertThat(shown.out())
          .contains("Notes/Ideas.md", "(read-only for DocGen)")
          .doesNotContain("Change it:");
      Result edit = cli().run("memory", "edit", read.toString(), "--body", "Changed.");
      assertThat(edit.exitCode()).isEqualTo(ExitCodes.CONFLICT);
      assertThat(edit.err()).contains("DocGen does not change this note", "in the vault itself");

      assertThat(cli().run("memory", "sync").out())
          .contains("Read 1 file: 0 added, 0 updated, 0 removed, 0 skipped.");

      assertThat(cli().run("memory", "disconnect").exitCode())
          .isEqualTo(ExitCodes.APPROVAL_REQUIRED);
      Result disconnected = cli().run("memory", "disconnect", "--yes");
      assertThat(disconnected.exitCode()).isZero();
      assertThat(disconnected.out())
          .contains("Disconnected the vault. Its files were not changed.");
      assertThat(ideas).hasContent("# Ideas\n\nA pangolin index for the docs.\n");

      // Nothing to disconnect: refused before the question.
      Result none = cli().run("memory", "disconnect");
      assertThat(none.exitCode()).isEqualTo(ExitCodes.CONFLICT);
      assertThat(none.err()).contains("No vault is connected.", "docgen memory connect");
      assertThat(cli().run("memory", "sync").exitCode()).isEqualTo(ExitCodes.CONFLICT);
    } finally {
      if (memory.status().vault() != null) {
        memory.disconnect();
      }
    }

    Result notAFolder = cli().run("memory", "connect", workspace.resolve("missing").toString());
    assertThat(notAFolder.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(notAFolder.err()).contains("One or more fields are invalid: path");
    assertThat(memory.status().vault()).isNull();
  }

  private Result add(String title, String... body) {
    List<String> args = new ArrayList<>(List.of("memory", "add", "--category", "PROBLEM"));
    args.addAll(List.of("--title", title));
    args.addAll(List.of(body));
    return cli().run(args.toArray(String[]::new));
  }

  private NoteContent note(MemoryCategory category, String title) {
    return new NoteContent(category, project, title, "Body of " + title + ".");
  }

  private static UUID proposal(MemoryCategory category, UUID project, String title, String body) {
    NoteDetail proposed = memory.agentWrite(new NoteContent(category, project, title, body), null);
    assertThat(proposed.info().state()).isEqualTo(NoteState.PROPOSED);
    return proposed.info().id();
  }

  private static MemorySearch searchFor(String text) {
    return new MemorySearch(text, null, null, 5);
  }

  /** The id printed after {@code label} at the start of a line. */
  private static UUID idAfter(String label, String out) {
    Matcher id = Pattern.compile("(?m)^" + Pattern.quote(label) + "\\s+(\\S+)").matcher(out);
    assertThat(id.find()).as("%s in%n%s", label, out).isTrue();
    return UUID.fromString(id.group(1));
  }

  private static String shortId(UUID id) {
    return id.toString().substring(0, 8);
  }

  private static byte[] concat(byte[] first, byte[] second) {
    byte[] both = new byte[first.length + second.length];
    System.arraycopy(first, 0, both, 0, first.length);
    System.arraycopy(second, 0, both, first.length, second.length);
    return both;
  }
}
