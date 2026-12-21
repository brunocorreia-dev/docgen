package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.MemoryStatusView;
import io.github.brunocorreiadev.docgen.api.model.NoteCreate;
import io.github.brunocorreiadev.docgen.api.model.NoteDetailView;
import io.github.brunocorreiadev.docgen.api.model.NotePageView;
import io.github.brunocorreiadev.docgen.api.model.NoteUpdate;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.api.model.SearchResultView;
import io.github.brunocorreiadev.docgen.api.model.SyncReportView;
import io.github.brunocorreiadev.docgen.api.model.VaultConnect;
import io.github.brunocorreiadev.docgen.api.model.VaultConnectedView;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteQuery;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.core.MemoryHints;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen memory}: DocGen's persistent knowledge (B5, D-38 to D-41, D-45).
 *
 * <p>Notes live in the database until a vault is connected; then DocGen writes its own notes under
 * the vault's {@code DocGen/} folder and reads, without ever changing them, the folders the user
 * includes. Every subcommand goes through the {@link Gateway}, so it answers the same in process
 * and through {@code docgen serve}.
 *
 * <p>Input the Core would refuse with a different sentence than the API (a limit out of range, an
 * empty change, a malformed hash) is checked here first, so a script reads one answer whichever
 * side does the work.
 */
@Command(
    name = "memory",
    description = "Search and write DocGen's memory, and connect an Obsidian vault.",
    subcommands = {
      MemoryCommand.Status.class,
      MemoryCommand.Connect.class,
      MemoryCommand.Disconnect.class,
      MemoryCommand.Sync.class,
      MemoryCommand.Search.class,
      MemoryCommand.ListNotes.class,
      MemoryCommand.Show.class,
      MemoryCommand.Add.class,
      MemoryCommand.Edit.class,
      MemoryCommand.Approve.class,
      MemoryCommand.Reject.class
    })
public final class MemoryCommand implements Callable<Integer> {

  /** Characters of the title shown in tables. */
  private static final int TITLE_COLUMN = 50;

  /** The {@code <note>} parameter, the same for every subcommand. */
  static final String NOTE_DESCRIPTION =
      "Id of the note, or its first " + NoteResolver.MIN_PREFIX + "+ characters.";

  /** A body file is read whole; four bytes a character is the most UTF-8 needs. */
  static final int MAX_BODY_FILE_BYTES = NoteContent.MAX_BODY_LENGTH * 4;

  private static final Pattern CONTENT_HASH = Pattern.compile("[0-9a-f]{64}");

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** {@code docgen memory status}. */
  @Command(name = "status", description = "Show the connected vault and how many notes there are.")
  static final class Status implements Callable<Integer> {

    private final CliContext context;

    Status(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      MemoryStatusView status = context.gateway().memoryStatus();
      Output output = context.output();
      if (output.json()) {
        output.json(status);
        return ExitCodes.OK;
      }
      printStatus(output, status);
      if (status.vault() == null) {
        output.line();
        output.line(
            "Notes are kept in DocGen's database. Connect a vault to keep them as Markdown:");
        output.line("  docgen memory connect <vault-path>");
      } else if (!status.vault().available()) {
        output.line();
        output.warn(
            "The vault cannot be reached: searches use the notes as they were, writes are refused.");
      }
      if (status.notes().proposed() > 0) {
        output.line();
        output.line("Review them: docgen memory list --pending");
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory connect <vault-path>}. */
  @Command(
      name = "connect",
      description = {
        "Connect an Obsidian vault, or change the folders read from the connected one.",
        "DocGen writes its notes only under DocGen/ in the vault. Folders given with"
            + " --include-folder are read and searched, never changed."
      })
  static final class Connect implements Callable<Integer> {

    @Parameters(paramLabel = "<vault-path>", description = "Folder of the vault.")
    String path;

    @Option(
        names = "--include-folder",
        paramLabel = "<folder>",
        description =
            "A folder of the vault, relative to it, whose notes DocGen may read (repeatable).")
    List<String> includedFolders;

    @Option(
        names = "--export-notes",
        description = "Also write the notes kept in DocGen's database into the vault.")
    boolean exportNotes;

    private final CliContext context;

    Connect(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path vault;
      try {
        vault = context.resolve(Path.of(path));
      } catch (InvalidPathException e) {
        throw CliException.usage("Not a valid path: " + path, MemoryHints.INVALID_VAULT_PATH);
      }
      // The Core checks the folder (exists, readable, not a system or DocGen folder) and the
      // included folders (inside the vault, outside DocGen/); the CLI only makes the path absolute.
      VaultConnectedView connected =
          context
              .gateway()
              .connectVault(
                  new VaultConnect(
                      vault.toString(),
                      includedFolders == null ? List.of() : List.copyOf(includedFolders),
                      exportNotes));
      Output output = context.output();
      if (output.json()) {
        output.json(connected);
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Connected the vault at " + connected.status().vault().path() + ".");
      if (connected.exported() > 0) {
        output.line(
            "Wrote "
                + Formats.count(connected.exported(), "note")
                + " from DocGen's database into DocGen/.");
      }
      printSync(output, connected.sync());
      output.line();
      printStatus(output, connected.status());
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory disconnect}: asks first, since DocGen forgets the vault's notes. */
  @Command(
      name = "disconnect",
      description = {
        "Disconnect the vault. Its files stay as they are; DocGen forgets the notes it read there"
            + " and the proposed changes to them.",
        "Asks for confirmation; --yes confirms in advance."
      })
  static final class Disconnect implements Callable<Integer> {

    private final CliContext context;

    Disconnect(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      MemoryStatusView status = gateway.memoryStatus();
      if (status.vault() == null) {
        // Checked before asking, with the Core's own answer: a question that changes nothing is
        // noise.
        throw new CliException(
            ExitCodes.CONFLICT,
            "VAULT_NOT_CONNECTED",
            "No vault is connected.",
            MemoryHints.VAULT_NOT_CONNECTED);
      }
      long forgotten = status.notes().vault() + status.notes().folders();
      if (!context.confirm(
          "Disconnect the vault at "
              + status.vault().path()
              + "? DocGen forgets "
              + Formats.count(forgotten, "note")
              + " read there; the files stay.")) {
        throw TaskCommand.notConfirmed();
      }
      MemoryStatusView after = gateway.disconnectVault();
      Output output = context.output();
      if (output.json()) {
        output.json(after);
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Disconnected the vault. Its files were not changed.");
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory sync}. */
  @Command(
      name = "sync",
      description = "Read the vault again now; DocGen also does it before using a stale catalog.")
  static final class Sync implements Callable<Integer> {

    private final CliContext context;

    Sync(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      SyncReportView report = context.gateway().syncVault();
      Output output = context.output();
      if (output.json()) {
        output.json(report);
        return ExitCodes.OK;
      }
      printSync(output, report);
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory search <words>...}. */
  @Command(name = "search", description = "Find active notes by their words, best match first.")
  static final class Search implements Callable<Integer> {

    @Parameters(paramLabel = "<words>", arity = "1..*", description = "What to look for.")
    List<String> words;

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description = "Only this project's notes and the global ones: id, name or directory.")
    String project;

    @Option(
        names = "--category",
        paramLabel = "<category>",
        description = "Only this category: ${COMPLETION-CANDIDATES}.")
    MemoryCategory category;

    @Option(
        names = "--limit",
        paramLabel = "<n>",
        defaultValue = "" + MemorySearch.DEFAULT_LIMIT,
        description = "Most notes to show, 1 to " + MemorySearch.MAX_LIMIT + " (default: 10).")
    int limit;

    private final CliContext context;

    Search(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      String text = String.join(" ", words).strip();
      if (text.isEmpty()) {
        throw CliException.usage("The search text is empty.", null);
      }
      if (text.length() > MemorySearch.MAX_TEXT_LENGTH) {
        throw CliException.usage(
            "The search text is longer than " + MemorySearch.MAX_TEXT_LENGTH + " characters.",
            null);
      }
      checkLimit(limit, MemorySearch.MAX_LIMIT);
      Gateway gateway = context.gateway();
      UUID projectId = projectId(context, gateway, project);
      SearchResultView result = gateway.searchMemory(text, projectId, category, limit);
      Output output = context.output();
      if (output.json()) {
        output.json(result);
        return ExitCodes.OK;
      }
      if (result.hits().isEmpty()) {
        output.line("No active note matches.");
        return ExitCodes.OK;
      }
      boolean first = true;
      for (SearchResultView.SearchHitView hit : result.hits()) {
        if (!first) {
          output.line();
        }
        first = false;
        output.line(
            Formats.shortId(hit.note().id())
                + "  "
                + category(hit.note().category())
                + "  "
                + TaskFormats.firstLine(hit.note().title(), TITLE_COLUMN)
                + String.format(Locale.ROOT, "  (score %.2f)", hit.score()));
        if (hit.snippet() != null && !hit.snippet().isBlank()) {
          output.block(TaskFormats.indent(hit.snippet()));
        }
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory list}: one page, the latest change first. */
  @Command(name = "list", description = "List notes, one page at a time, latest change first.")
  static final class ListNotes implements Callable<Integer> {

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description = "Only this project's notes: id, start of the id, name or directory.")
    String project;

    @Option(
        names = "--category",
        paramLabel = "<category>",
        description = "Only this category: ${COMPLETION-CANDIDATES}.")
    MemoryCategory category;

    @ArgGroup(exclusive = true)
    StateChoice stateChoice;

    /** {@code --state} and {@code --pending} say the same thing; one of them at most. */
    static final class StateChoice {
      @Option(
          names = "--state",
          paramLabel = "<state>",
          description = "Only notes in this state: ${COMPLETION-CANDIDATES}.")
      NoteState state;

      @Option(names = "--pending", description = "Only the proposals waiting for your approval.")
      boolean pending;

      NoteState value() {
        return pending ? NoteState.PROPOSED : state;
      }
    }

    @Option(
        names = "--limit",
        paramLabel = "<n>",
        defaultValue = "20",
        description =
            "Notes per page, 1 to " + NoteQuery.MAX_LIMIT + " (default: ${DEFAULT-VALUE}).")
    int limit;

    @Option(
        names = "--cursor",
        paramLabel = "<cursor>",
        description = "Next page, as printed by the previous page. Keep the same options.")
    String cursor;

    private final CliContext context;

    ListNotes(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      checkLimit(limit, NoteQuery.MAX_LIMIT);
      Gateway gateway = context.gateway();
      UUID projectId = projectId(context, gateway, project);
      NoteState state = stateChoice == null ? null : stateChoice.value();
      NotePageView page =
          gateway.notes(new Gateway.NoteFilter(projectId, category, state, limit, cursor));
      Output output = context.output();
      if (output.json()) {
        output.json(page);
        return ExitCodes.OK;
      }
      if (page.items().isEmpty()) {
        output.line(cursor == null ? "No notes." : "No more notes.");
        return ExitCodes.OK;
      }
      output.table(
          List.of("ID", "CATEGORY", "STATE", "STORE", "UPDATED", "TITLE"),
          page.items().stream()
              .map(n ->
                  List.of(
                      Formats.shortId(n.id()),
                      category(n.category()),
                      n.state(),
                      n.store(),
                      TaskFormats.time(n.updatedAt()),
                      TaskFormats.firstLine(n.title(), TITLE_COLUMN)))
              .toList());
      if (page.nextCursor() != null) {
        output.line();
        // The cursor is base64url: safe to print and to paste into a shell without quotes.
        output.line("More notes: repeat the command with --cursor " + page.nextCursor());
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory show <note>}. */
  @Command(name = "show", description = "Show a note: where it is kept, who wrote it, its text.")
  static final class Show implements Callable<Integer> {

    @Parameters(paramLabel = "<note>", description = NOTE_DESCRIPTION)
    String reference;

    private final CliContext context;

    Show(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      NoteDetailView note = new NoteResolver(gateway).resolve(reference);
      Output output = context.output();
      if (output.json()) {
        output.json(note);
        return ExitCodes.OK;
      }
      details(output, note, projectNames(gateway));
      next(output, note);
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory add}: a note written by the user, applied at once. */
  @Command(
      name = "add",
      description = {
        "Write a note. Project categories need a project: the current directory's by default.",
        "Global categories (PREFERENCE, PRINCIPLE, CONVENTION) take none."
      })
  static final class Add implements Callable<Integer> {

    @Option(
        names = "--category",
        required = true,
        paramLabel = "<category>",
        description = "${COMPLETION-CANDIDATES}.")
    MemoryCategory category;

    @Option(
        names = "--title",
        required = true,
        paramLabel = "<title>",
        description = "Title, up to " + NoteContent.MAX_TITLE_LENGTH + " characters.")
    String title;

    @ArgGroup(exclusive = true, multiplicity = "1")
    BodySource body;

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description = "The project the note is about: id, start of the id, name or directory.")
    String project;

    private final CliContext context;

    Add(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      checkTitle(title);
      String text = body.read(context);
      Gateway gateway = context.gateway();
      // A category about a project defaults to the current directory's project, like the other
      // commands; an optional one is global unless --project names a project. A global category
      // with --project is refused by the Core, with the same sentence on both sides.
      UUID projectId =
          project == null && category.projectRule() != MemoryCategory.ProjectRule.REQUIRED
              ? null
              : UUID.fromString(
                  new ProjectResolver(gateway, context.workingDirectory()).resolve(project).id());
      NoteDetailView note =
          gateway.createNote(
              new NoteCreate(
                  category.name(), projectId == null ? null : projectId.toString(), title, text));
      Output output = context.output();
      if (output.json()) {
        output.json(note);
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Wrote note " + Formats.shortId(note.id()) + ".");
      output.line();
      details(output, note, projectNames(gateway));
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory edit <note>}: against the version read, never over someone's change. */
  @Command(
      name = "edit",
      description = {
        "Change the title or the text of a note DocGen wrote.",
        "The change is made against the note as it is now, or as it was at --base-hash: if it"
            + " changed since, nothing is applied."
      })
  static final class Edit implements Callable<Integer> {

    @Parameters(paramLabel = "<note>", description = NOTE_DESCRIPTION)
    String reference;

    @Option(
        names = "--title",
        paramLabel = "<title>",
        description = "New title, up to " + NoteContent.MAX_TITLE_LENGTH + " characters.")
    String title;

    @ArgGroup(exclusive = true)
    BodySource body;

    @Option(
        names = "--base-hash",
        paramLabel = "<hash>",
        description = "Content hash of the version you read, as 'docgen memory show' prints it.")
    String baseHash;

    private final CliContext context;

    Edit(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      if (title == null && body == null) {
        throw CliException.usage(
            "Nothing to change.", "Give --title, --body or --body-file, or more than one.");
      }
      if (title != null) {
        checkTitle(title);
      }
      if (baseHash != null && !CONTENT_HASH.matcher(baseHash).matches()) {
        throw CliException.usage(
            "Not a content hash: '" + baseHash + "'.",
            "Copy the 64 hex digits 'docgen memory show <note>' prints as Content hash.");
      }
      String text = body == null ? null : body.read(context);
      Gateway gateway = context.gateway();
      NoteDetailView current = new NoteResolver(gateway).resolve(reference);
      // Without --base-hash the change is made against the note as just read: it still fails,
      // rather than overwrites, if the note changes between this read and the write.
      String base = baseHash != null ? baseHash : current.contentHash();
      NoteDetailView changed =
          gateway.updateNote(UUID.fromString(current.id()), new NoteUpdate(title, text, base));
      Output output = context.output();
      if (output.json()) {
        output.json(changed);
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Changed note " + Formats.shortId(changed.id()) + ".");
      output.field("Content hash", changed.contentHash());
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory approve <note>}: a proposal becomes, or changes, an active note. */
  @Command(
      name = "approve",
      description = "Approve a proposed note, or a proposed change to a note, written by an agent.")
  static final class Approve implements Callable<Integer> {

    @Parameters(paramLabel = "<note>", description = NOTE_DESCRIPTION)
    String reference;

    private final CliContext context;

    Approve(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      NoteDetailView proposal = new NoteResolver(gateway).resolve(reference);
      NoteDetailView active = gateway.approveNote(UUID.fromString(proposal.id()));
      Output output = context.output();
      if (output.json()) {
        output.json(active);
        return ExitCodes.OK;
      }
      // A revision is applied to the note it revises, which keeps its own id.
      output.line(
          Style.GREEN,
          "Approved: note "
              + Formats.shortId(active.id())
              + " is active ("
              + TaskFormats.firstLine(active.title(), TITLE_COLUMN)
              + ").");
      return ExitCodes.OK;
    }
  }

  /** {@code docgen memory reject <note>}: the proposal is deleted, so it asks first. */
  @Command(
      name = "reject",
      description = {
        "Reject a proposed note or change: it is deleted.",
        "Asks for confirmation; --yes confirms in advance."
      })
  static final class Reject implements Callable<Integer> {

    @Parameters(paramLabel = "<note>", description = NOTE_DESCRIPTION)
    String reference;

    private final CliContext context;

    Reject(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      NoteDetailView proposal = new NoteResolver(gateway).resolve(reference);
      String id = Formats.shortId(proposal.id());
      if (!proposal.state().equals(NoteState.PROPOSED.name())) {
        // The Core's refusal, given before the question: rejecting deletes, and only proposals.
        throw new CliException(
            ExitCodes.CONFLICT,
            "INVALID_STATE",
            "Not allowed now: this note is not a proposal.",
            null);
      }
      if (!context.confirm(
          "Reject proposal "
              + id
              + " ("
              + TaskFormats.firstLine(proposal.title(), TITLE_COLUMN)
              + ")? It is deleted.")) {
        throw TaskCommand.notConfirmed();
      }
      gateway.rejectNote(UUID.fromString(proposal.id()));
      Output output = context.output();
      if (output.json()) {
        // The API answers 204 with no body: a script gets the id it rejected.
        output.json(Map.of("id", proposal.id(), "rejected", true));
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Rejected proposal " + id + ": it was deleted.");
      return ExitCodes.OK;
    }
  }

  /** The text of a note: on the command line, or in a file. */
  static final class BodySource {

    @Option(names = "--body", paramLabel = "<text>", description = "The text, in Markdown.")
    String text;

    @Option(
        names = "--body-file",
        paramLabel = "<file>",
        description = "A UTF-8 file with the text, in Markdown.")
    String file;

    /** The text, checked against the Core's limits. */
    String read(CliContext context) {
      String body = text != null ? text : readFile(context);
      if (body.isEmpty()) {
        throw CliException.usage("The text of the note is empty.", null);
      }
      if (body.length() > NoteContent.MAX_BODY_LENGTH) {
        throw CliException.usage(
            "The text of the note is longer than " + NoteContent.MAX_BODY_LENGTH + " characters.",
            "Keep a note to what is worth remembering; link to the document instead.");
      }
      return body;
    }

    /**
     * Strict UTF-8: a file in another encoding is refused rather than stored with replacement
     * characters. Only the first {@link #MAX_BODY_FILE_BYTES} bytes are ever read.
     */
    private String readFile(CliContext context) {
      Path path;
      try {
        path = context.resolve(Path.of(file));
      } catch (InvalidPathException e) {
        throw CliException.usage("Not a valid path: " + file, null);
      }
      byte[] bytes;
      try (InputStream in = Files.newInputStream(path)) {
        bytes = in.readNBytes(MAX_BODY_FILE_BYTES + 1);
      } catch (IOException e) {
        throw CliException.usage("Cannot read " + path + ".", "Check that the file exists.");
      }
      if (bytes.length > MAX_BODY_FILE_BYTES) {
        throw CliException.usage(
            "The text of the note is longer than " + NoteContent.MAX_BODY_LENGTH + " characters.",
            "Keep a note to what is worth remembering; link to the document instead.");
      }
      String decoded;
      try {
        decoded =
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
      } catch (CharacterCodingException e) {
        throw CliException.usage(path + " is not UTF-8 text.", "Save it as UTF-8 and try again.");
      }
      // A byte order mark is how some editors say "UTF-8"; it is not part of the text.
      return decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
    }
  }

  private static void checkTitle(String title) {
    if (title.isEmpty()) {
      throw CliException.usage("The title is empty.", null);
    }
    if (title.length() > NoteContent.MAX_TITLE_LENGTH) {
      throw CliException.usage(
          "The title is longer than " + NoteContent.MAX_TITLE_LENGTH + " characters.", null);
    }
  }

  private static void checkLimit(int limit, int max) {
    if (limit < 1 || limit > max) {
      throw CliException.usage("--limit must be between 1 and " + max + ".", null);
    }
  }

  private static UUID projectId(CliContext context, Gateway gateway, String project) {
    return project == null
        ? null
        : UUID.fromString(
            new ProjectResolver(gateway, context.workingDirectory()).resolve(project).id());
  }

  private static Map<String, String> projectNames(Gateway gateway) {
    return gateway.projects().stream()
        .collect(Collectors.toMap(ProjectView::id, ProjectView::name));
  }

  /** A note found in the vault without DocGen's frontmatter has no category. */
  private static String category(String category) {
    return category == null ? "-" : category;
  }

  private static void printStatus(Output output, MemoryStatusView status) {
    MemoryStatusView.VaultView vault = status.vault();
    if (vault == null) {
      output.field("Vault", "not connected");
    } else {
      output.field("Vault", vault.path() + (vault.available() ? "" : " (cannot be reached)"));
      output.field(
          "Read-only",
          vault.includedFolders().isEmpty() ? "-" : String.join(", ", vault.includedFolders()));
      output.field("Connected", TaskFormats.time(vault.connectedAt()));
      output.field("Read", vault.syncedAt() == null ? "never" : TaskFormats.time(vault.syncedAt()));
    }
    MemoryStatusView.NoteCountsView notes = status.notes();
    output.field(
        "Notes",
        Formats.count(notes.active(), "active note")
            + ", "
            + Formats.count(notes.proposed(), "proposal")
            + " waiting for approval");
    output.field(
        "Kept in",
        "database "
            + notes.internal()
            + ", vault DocGen/ "
            + notes.vault()
            + ", read-only folders "
            + notes.folders());
  }

  private static void printSync(Output output, SyncReportView report) {
    output.line(
        "Read "
            + Formats.count(report.files(), "file")
            + ": "
            + report.added()
            + " added, "
            + report.updated()
            + " updated, "
            + report.removed()
            + " removed, "
            + report.skipped()
            + " skipped.");
    if (report.truncated()) {
      output.warn(
          "The vault has more Markdown files than DocGen reads: the rest are not searched.");
    }
  }

  /** The fields of {@code docgen memory show}, also printed after {@code add}. */
  private static void details(Output output, NoteDetailView note, Map<String, String> projects) {
    output.field("Note", note.id());
    output.field("Title", note.title());
    output.field("Category", category(note.category()));
    output.field(
        "Project",
        note.projectId() == null
            ? "global"
            : projects.getOrDefault(note.projectId(), "(removed project)")
                + " ("
                + note.projectId()
                + ")");
    output.field("State", note.state());
    output.field("Kept in", note.store() + (note.path() == null ? "" : " " + note.path()));
    output.field("Written by", note.origin() + (note.managed() ? "" : " (read-only for DocGen)"));
    if (note.editedOutside()) {
      output.field("Edited", "outside DocGen since DocGen last wrote it");
    }
    if (note.revisionOf() != null) {
      output.field("Revises", note.revisionOf());
    }
    if (note.taskId() != null) {
      output.field("Task", note.taskId());
    }
    output.field("Created", TaskFormats.time(note.createdAt()));
    output.field("Updated", TaskFormats.time(note.updatedAt()));
    output.field("Content hash", note.contentHash());
    output.line();
    output.block(TaskFormats.indent(note.body()));
  }

  /** What the user can do next with the note, as commands to copy. */
  private static void next(Output output, NoteDetailView note) {
    String id = Formats.shortId(note.id());
    if (note.state().equals(NoteState.PROPOSED.name())) {
      output.line();
      output.line("Next: docgen memory approve " + id + "    Reject: docgen memory reject " + id);
    } else if (note.managed()) {
      output.line();
      output.line("Change it: docgen memory edit " + id + " --body-file <file>");
    }
  }
}
