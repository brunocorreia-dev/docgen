package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.backend.persistence.BackupException;
import io.github.brunocorreiadev.docgen.backend.persistence.BackupService;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopies;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Contents;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Kind;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.VersionProvider;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen backup}: copies of everything DocGen keeps, which is all in one encrypted database.
 *
 * <p>A copy opens only with the key of the data directory it came from, and that key only opens in
 * the same account of the same computer. The texts say so wherever a user could think otherwise.
 */
@Command(
    name = "backup",
    description = {
      "Copy what DocGen keeps, check a copy, and bring one back in a new folder.",
      "A copy has the projects, tasks, plans, reports, settings and notes, and opens only in this"
          + " account of this computer. Your repositories and your vault are not in it."
    },
    subcommands = {
      BackupCommand.Create.class,
      BackupCommand.ListCopies.class,
      BackupCommand.Verify.class,
      BackupCommand.Restore.class
    })
public final class BackupCommand implements Callable<Integer> {

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /**
   * A copy, for {@code --output json}.
   *
   * @param kind {@code REQUESTED} or {@code BEFORE_MIGRATION}
   * @param application version of the DocGen that made it; null in a copy from before a migration
   */
  record CopyView(
      String file,
      String kind,
      String createdAt,
      long bytes,
      String schemaVersion,
      String application,
      Long projects,
      Long tasks,
      Long notes) {

    static CopyView of(DatabaseCopy copy) {
      DatabaseCopy.Description says = copy.description();
      return new CopyView(
          copy.file().toString(),
          copy.kind().name(),
          copy.createdAt().toString(),
          copy.bytes(),
          copy.schemaVersion(),
          says == null ? null : says.application(),
          says == null ? null : says.projects(),
          says == null ? null : says.tasks(),
          says == null ? null : says.notes());
    }
  }

  /**
   * What was read in a copy, for {@code --output json}.
   *
   * @param restoredTo the new data directory; null when the copy was only checked
   */
  record ContentsView(
      String file,
      String schemaVersion,
      boolean newer,
      long projects,
      long writableProjects,
      long tasks,
      long notes,
      long rows,
      String restoredTo) {

    static ContentsView of(Path file, Contents contents, Path restoredTo) {
      return new ContentsView(
          file.toString(),
          contents.schemaVersion(),
          contents.newer(),
          contents.projects(),
          contents.writableProjects(),
          contents.tasks(),
          contents.notes(),
          contents.rows(),
          restoredTo == null ? null : restoredTo.toString());
    }
  }

  /** {@code docgen backup create}. */
  @Command(
      name = "create",
      description = {
        "Make a copy, open it and read it whole before saying that it is ready.",
        "Needs the DocGen app and 'docgen serve' closed. Never replaces or deletes another copy."
      })
  static final class Create implements Callable<Integer> {

    @Option(
        names = "--to",
        paramLabel = "<folder>",
        description =
            "Where to put it: a folder that exists (default: 'backups' in the data directory).")
    private Path to;

    private final CliContext context;

    Create(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path folder = to == null ? null : existingFolder(context, to);
      Path data = context.dataDirectory();
      if (!DataDirectory.isSetUp(data)) {
        throw CliException.notFound(
            "There is nothing to copy: DocGen keeps no data in " + data + " yet.",
            "Run 'docgen init' first, or say where the data is with --data-dir.");
      }
      BackupService backups = context.core().service(BackupService.class);
      DatabaseCopy copy;
      try {
        copy = backups.create(folder, VersionProvider.applicationVersion());
      } catch (BackupException e) {
        throw e.reason() == BackupException.Reason.DAMAGED
            ? new CliException(
                ExitCodes.CONFLICT,
                "BACKUP_DAMAGED",
                "The database in use does not read whole, so there is no new copy of it.",
                "Leave "
                    + data
                    + " as it is, and bring back an earlier copy: 'docgen backup list'.")
            : refusal(e, data);
      } catch (IOException e) {
        throw notWritable(folder == null ? data : folder, e);
      }
      Output output = context.output();
      if (output.json()) {
        output.json(CopyView.of(copy));
        return ExitCodes.OK;
      }
      DatabaseCopy.Description says = copy.description();
      output.line("The copy is ready: " + copy.file() + " (" + Formats.bytes(copy.bytes()) + ")");
      output.line(
          "It has "
              + contents(says.projects(), says.tasks(), says.notes())
              + ", and was opened and read whole.");
      output.line();
      output.line(
          "It opens only in this account of this computer, and only while this folder exists:");
      output.line("  " + data.resolve("keys"));
      output.line("The key is not in the copy. Without that folder nobody can open the copy.");
      return ExitCodes.OK;
    }
  }

  /** {@code docgen backup list}. */
  @Command(
      name = "list",
      description = {
        "List the copies, the newest first, without opening them.",
        "DocGen also makes one before it updates its database, and keeps the last five of those."
      })
  static final class ListCopies implements Callable<Integer> {

    @Option(
        names = "--from",
        paramLabel = "<folder>",
        description = "Another folder to look in (default: 'backups' in the data directory).")
    private Path from;

    private final CliContext context;

    ListCopies(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path folder = from == null ? backups(context) : existingFolder(context, from);
      List<DatabaseCopy> copies = copies(folder);
      Output output = context.output();
      if (output.json()) {
        output.json(copies.stream().map(CopyView::of).toList());
        return ExitCodes.OK;
      }
      if (copies.isEmpty()) {
        output.line("There is no copy in " + folder + ".");
        output.line("Make one with 'docgen backup create'.");
        return ExitCodes.OK;
      }
      output.line("In " + folder + ":");
      output.table(
          List.of("NAME", "MADE", "SIZE", "WHY", "PROJECTS", "TASKS", "NOTES"),
          copies.stream().map(ListCopies::row).toList());
      return ExitCodes.OK;
    }

    private static List<String> row(DatabaseCopy copy) {
      DatabaseCopy.Description says = copy.description();
      return List.of(
          copy.file().getFileName().toString(),
          TaskFormats.time(copy.createdAt()),
          Formats.bytes(copy.bytes()),
          copy.kind() == Kind.REQUESTED ? "you asked" : "before an update",
          says == null ? "" : Long.toString(says.projects()),
          says == null ? "" : Long.toString(says.tasks()),
          says == null ? "" : Long.toString(says.notes()));
    }
  }

  /** {@code docgen backup verify}. */
  @Command(
      name = "verify",
      description = {
        "Check that a copy is as it was written, opens with the key of this data directory, and"
            + " reads whole.",
        "Changes nothing, neither the copy nor the data."
      })
  static final class Verify implements Callable<Integer> {

    @Parameters(
        paramLabel = "<copy>",
        arity = "0..1",
        description =
            "A name from 'docgen backup list', or the path of a file (default: the newest one).")
    private String copy;

    private final CliContext context;

    Verify(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path file = copy == null ? newest() : file(context, copy);
      Contents contents;
      try {
        contents = DatabaseCopies.verify(file, keyOwner(context));
      } catch (BackupException e) {
        throw refusal(e, context.dataDirectory());
      } catch (IOException e) {
        throw notReadable(file, e);
      }
      Output output = context.output();
      if (output.json()) {
        output.json(ContentsView.of(file, contents, null));
        return ExitCodes.OK;
      }
      output.line("The copy is good: " + file);
      output.line(
          "It opens with the key of this data directory and reads whole: "
              + contents(contents.projects(), contents.tasks(), contents.notes())
              + ".");
      if (contents.newer()) {
        output.warn(
            "A newer DocGen made it (schema version "
                + contents.schemaVersion()
                + "). Update DocGen before you bring it back.");
      }
      return ExitCodes.OK;
    }

    private Path newest() {
      Path folder = backups(context);
      return copies(folder).stream()
          .findFirst()
          .map(DatabaseCopy::file)
          .orElseThrow(() ->
              CliException.notFound(
                  "There is no copy in " + folder + ".",
                  "Make one with 'docgen backup create', or give the path of a file."));
    }
  }

  /** {@code docgen backup restore}. */
  @Command(
      name = "restore",
      description = {
        "Bring a copy back in a new data directory, beside the one in use, which stays as it is.",
        "Needs the key of the data directory that the copy came from. It says how to use the new"
            + " folder; DocGen does not change to it by itself."
      })
  static final class Restore implements Callable<Integer> {

    @Parameters(
        paramLabel = "<copy>",
        description = "A name from 'docgen backup list', or the path of a file.")
    private String copy;

    @Option(
        names = "--into",
        required = true,
        paramLabel = "<new-folder>",
        description = "The data directory to create. Nothing may be there yet.")
    private Path into;

    private final CliContext context;

    Restore(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Path file = file(context, copy);
      Path data = context.dataDirectory();
      Path target = context.resolve(into);
      if (target.startsWith(data)) {
        throw CliException.usage(
            target + " is inside the data directory in use.",
            "Choose a folder outside " + data + ".");
      }
      if (target.getParent() == null || !Files.isDirectory(target.getParent())) {
        throw CliException.notFound(
            "The folder " + target.getParent() + " does not exist.",
            "Create it first, or choose another one.");
      }
      Contents contents;
      try {
        contents = DatabaseCopies.restore(file, keyOwner(context), target);
      } catch (BackupException e) {
        throw refusal(e, data);
      } catch (IOException e) {
        throw notWritable(target, e);
      }
      Output output = context.output();
      if (output.json()) {
        output.json(ContentsView.of(file, contents, target));
        return ExitCodes.OK;
      }
      output.line(
          "Restored into "
              + target
              + ": "
              + contents(contents.projects(), contents.tasks(), contents.notes())
              + ".");
      output.line("Nothing changed in " + data + ".");
      if (contents.writableProjects() > 0) {
        output.warn(
            "DocGen may write in "
                + Formats.count(contents.writableProjects(), "repository", "repositories")
                + " there, as on the day of the copy. Check it before you run a task.");
      }
      output.line();
      output.line("Look at it with:");
      output.line("  docgen --data-dir \"" + target + "\" project list");
      output.line(
          "To go on with it, close DocGen and give the folders each other's name. The other");
      output.line("copies open there too: the key is the same.");
      return ExitCodes.OK;
    }
  }

  private static String contents(long projects, long tasks, long notes) {
    return Formats.count(projects, "project")
        + ", "
        + Formats.count(tasks, "task")
        + " and "
        + Formats.count(notes, "note");
  }

  private static Path backups(CliContext context) {
    return context.dataDirectory().resolve("backups");
  }

  private static Path existingFolder(CliContext context, Path given) {
    Path folder = context.resolve(given);
    if (!Files.isDirectory(folder)) {
      throw CliException.notFound(
          "The folder " + folder + " does not exist.", "Create it first, or choose another one.");
    }
    return folder;
  }

  private static List<DatabaseCopy> copies(Path folder) {
    try {
      return DatabaseCopies.list(folder);
    } catch (IOException e) {
      throw notReadable(folder, e);
    }
  }

  /** The file the user means: a path, or a name in the folder of the data directory. */
  private static Path file(CliContext context, String given) {
    try {
      Path file = context.resolve(Path.of(given));
      if (Files.isRegularFile(file)) {
        return file;
      }
      Path named = backups(context).resolve(given).normalize();
      if (named.startsWith(backups(context)) && Files.isRegularFile(named)) {
        return named;
      }
    } catch (InvalidPathException e) {
      // No file can have this name, so there is no such copy either.
    }
    throw CliException.notFound(
        "There is no copy '" + given + "'.", "Run 'docgen backup list' to see the names.");
  }

  /** The data directory whose key opens the copies. Looking for it creates nothing. */
  private static DataDirectory keyOwner(CliContext context) throws IOException {
    Path data = context.dataDirectory();
    if (!Files.isDirectory(data)) {
      throw new BackupException(
          BackupException.Reason.NO_KEY, "There is no data directory " + data + ".");
    }
    return DataDirectory.ensureCreated(data);
  }

  private static CliException refusal(BackupException e, Path data) {
    return switch (e.reason()) {
      case NOT_A_BACKUP ->
          new CliException(
              ExitCodes.CONFLICT,
              "BACKUP_INVALID",
              e.getMessage(),
              "Run 'docgen backup list' to see the copies.");
      case DAMAGED ->
          new CliException(
              ExitCodes.CONFLICT,
              "BACKUP_DAMAGED",
              e.getMessage(),
              "Use another copy: 'docgen backup list'.");
      case NO_KEY ->
          new CliException(
              ExitCodes.CONFLICT,
              "BACKUP_KEY_MISSING",
              e.getMessage(),
              "A copy opens only with the key of the data directory it came from. Say where that is"
                  + " with --data-dir. Without its 'keys' folder nobody can open the copy.");
      case OTHER_KEY ->
          new CliException(
              ExitCodes.CONFLICT,
              "BACKUP_KEY_MISMATCH",
              e.getMessage(),
              "It came from another data directory, account or computer than "
                  + data
                  + ", or was damaged when it was made.");
      case FOLDER_EXISTS ->
          new CliException(
              ExitCodes.CONFLICT,
              "FILE_EXISTS",
              e.getMessage() + " It was left as it is.",
              "Choose the name of a folder that does not exist yet.");
      case NO_SPACE ->
          new CliException(
              ExitCodes.CONFLICT,
              "DISK_FULL",
              e.getMessage(),
              "Free some space, or choose a folder on another disk.");
    };
  }

  private static CliException notReadable(Path file, IOException e) {
    return new CliException(
        ExitCodes.CONFLICT,
        "FILE_NOT_READABLE",
        "Could not read " + file + " (" + e.getClass().getSimpleName() + ").",
        "Check the permissions and whether another program has it open.");
  }

  private static CliException notWritable(Path folder, IOException e) {
    return new CliException(
        ExitCodes.CONFLICT,
        "FILE_NOT_WRITABLE",
        "Could not write in " + folder + " (" + e.getClass().getSimpleName() + ").",
        "Check the permissions of the folder and the free disk space, or choose another folder.");
  }
}
