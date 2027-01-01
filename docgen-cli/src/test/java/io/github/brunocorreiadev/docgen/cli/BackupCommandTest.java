package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.cli.CliRunner.Result;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code docgen backup}: from a copy to a data directory that works, in the words of the CLI. */
class BackupCommandTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;
  private Path work;
  private Path data;

  @BeforeEach
  void prepare() throws IOException {
    work = Files.createDirectory(temp.resolve("trabalho"));
    data = temp.resolve("dados do DocGen");
  }

  /** Without a Core: whatever opens one fails the test. */
  private Result run(String... args) {
    return new CliRunner(work).env(CliContext.DATA_DIR_ENV, data.toString()).run(args);
  }

  private Result runWithCore(Path dataDirectory, String... args) {
    return new CliRunner(work)
        .core(InProcessCore::open)
        .env(CliContext.DATA_DIR_ENV, dataDirectory.toString())
        .run(args);
  }

  /** A data directory with one project, and the copy made of it. */
  private Path projectAndCopy(String... options) throws IOException {
    Path repository = Files.createDirectory(temp.resolve("loja"));
    Files.writeString(repository.resolve("README.md"), "# Loja\n");
    assertThat(runWithCore(data, "project", "add", repository.toString()).exitCode()).isZero();
    String[] create =
        Stream.concat(Stream.of("backup", "create"), Stream.of(options)).toArray(String[]::new);
    Result made = runWithCore(data, create);
    assertThat(made.exitCode()).as(made.err()).isZero();
    assertThat(made.out())
        .contains("The copy is ready: ", "1 project, 0 tasks and 0 notes", "opened and read whole")
        .contains("only in this account of this computer", data.resolve("keys").toString());
    Path folder = options.length == 0 ? data.resolve("backups") : Path.of(options[1]);
    return files(folder).getFirst();
  }

  private static List<Path> files(Path folder) throws IOException {
    try (Stream<Path> files = Files.list(folder)) {
      return files.sorted().toList();
    }
  }

  @Test
  void aCopyIsMadeListedCheckedAndBroughtBack() throws Exception {
    Path copy = projectAndCopy();
    String name = copy.getFileName().toString();

    Result list = run("backup", "list");
    assertThat(list.exitCode()).isZero();
    assertThat(list.out()).contains(name, "you asked");

    Result verified = run("backup", "verify");
    assertThat(verified.exitCode()).isZero();
    assertThat(verified.out())
        .contains("The copy is good: " + copy, "reads whole: 1 project, 0 tasks and 0 notes.");
    assertThat(run("backup", "verify", name).out()).isEqualTo(verified.out());
    assertThat(run("backup", "verify", copy.toString()).out()).isEqualTo(verified.out());

    Path restored = temp.resolve("dados de volta");
    Result back = run("backup", "restore", name, "--into", restored.toString());
    assertThat(back.exitCode()).as(back.err()).isZero();
    assertThat(back.out())
        .contains("Restored into " + restored + ": 1 project", "Nothing changed in " + data)
        .contains("docgen --data-dir \"" + restored + "\" project list");
    assertThat(back.err()).isEmpty();
    assertThat(runWithCore(restored, "project", "list").out()).contains("loja");
    assertThat(run("--data-dir", restored.toString(), "backup", "verify", copy.toString()).out())
        .as("the copies open with the folder that came back too")
        .isEqualTo(verified.out());
    assertThat(runWithCore(data, "project", "list").out()).contains("loja");
  }

  @Test
  void aProgramGetsTheSameAsDocuments() throws Exception {
    Path elsewhere = Files.createDirectory(temp.resolve("outro disco"));
    projectAndCopy("--to", elsewhere.toString());
    assertThat(data.resolve("backups")).doesNotExist();

    JsonNode made = JSON.readTree(runWithCore(data, "backup", "create", "-o", "json").out());
    assertThat(made.path("kind").asString()).isEqualTo("REQUESTED");
    assertThat(made.path("projects").asInt()).isEqualTo(1);
    assertThat(made.path("application").asString()).isEqualTo(VersionProvider.applicationVersion());
    JsonNode list =
        JSON.readTree(run("backup", "list", "--from", elsewhere.toString(), "-o", "json").out());
    assertThat(list.size()).isEqualTo(1);
    assertThat(list.path(0).path("projects").asInt()).isEqualTo(1);
    JsonNode verified = JSON.readTree(run("backup", "verify", "-o", "json").out());
    assertThat(verified.path("file")).isEqualTo(made.path("file"));
    assertThat(verified.path("newer").asBoolean()).isFalse();
    assertThat(verified.path("restoredTo").isNull()).isTrue();
  }

  /** What this is for: the database is gone or damaged, and the Core does not start any more. */
  @Test
  void aCopyComesBackWhenTheDatabaseDoesNotOpenAnyMore() throws Exception {
    Path copy = projectAndCopy();
    Path database = data.resolve("database").resolve("docgen.mv.db");
    Files.write(database, new byte[200_000], StandardOpenOption.WRITE);
    Result refused = runWithCore(data, "project", "list");
    assertThat(refused.exitCode()).isNotZero();
    // From the failure to the diagnosis, and from there to the copy.
    assertThat(refused.err()).contains("'docgen doctor'");
    assertThat(runWithCore(data, "doctor").out())
        .contains("Next action: ", "'docgen backup verify'", "'docgen backup restore'");

    assertThat(run("backup", "verify", copy.toString()).exitCode()).isZero();
    Path restored = temp.resolve("restored");
    Result back = run("backup", "restore", copy.toString(), "--into", restored.toString());

    assertThat(back.exitCode()).as(back.err()).isZero();
    assertThat(runWithCore(restored, "project", "list").out()).contains("loja");
  }

  @Test
  void aPermissionToWriteComesBackTooAndIsPointedOut() throws Exception {
    projectAndCopy();
    assertThat(runWithCore(data, "project", "allow-writes", "loja", "--yes").exitCode()).isZero();
    assertThat(runWithCore(data, "backup", "create").exitCode()).isZero();
    assertThat(runWithCore(data, "project", "deny-writes", "loja").exitCode()).isZero();

    Path newest = files(data.resolve("backups")).getLast();
    Result back =
        run("backup", "restore", newest.toString(), "--into", temp.resolve("back").toString());

    assertThat(back.exitCode()).isZero();
    assertThat(back.err()).contains("DocGen may write in 1 repository there");
  }

  @Test
  void aCopyThatCannotBeUsedSaysWhy() throws Exception {
    Path copy = projectAndCopy();
    byte[] bytes = Files.readAllBytes(copy);
    bytes[bytes.length / 2] ^= 1;
    Path damaged = Files.write(work.resolve("damaged.zip"), bytes);
    Path other = Files.writeString(work.resolve("photo.zip"), "no zip");
    Path otherData = temp.resolve("another account");
    assertThat(runWithCore(otherData, "project", "list").exitCode()).isZero();

    assertRefused(
        run("backup", "verify", "damaged.zip", "--output", "json"),
        4,
        "BACKUP_DAMAGED",
        damaged.toString());
    assertRefused(
        run("backup", "verify", "photo.zip", "--output", "json"),
        4,
        "BACKUP_DAMAGED",
        other.toString());
    assertRefused(
        run("backup", "verify", "nothing.zip", "--output", "json"), 3, "NOT_FOUND", "nothing.zip");
    // What no file can be called: on Windows, every name with '*' or ':'; a NUL everywhere.
    assertRefused(
        run("backup", "verify", "no\0thing", "--output", "json"), 3, "NOT_FOUND", "backup list");
    assertRefused(
        run("backup", "verify", "../loja/README.md", "--output", "json"),
        4,
        "BACKUP_DAMAGED",
        "README.md");
    assertRefused(
        run(
            "--data-dir",
            otherData.toString(),
            "backup",
            "verify",
            copy.toString(),
            "--output",
            "json"),
        4,
        "BACKUP_KEY_MISMATCH",
        "another data directory, account or computer");
    Path nowhere = temp.resolve("nowhere");
    assertRefused(
        run(
            "--data-dir",
            nowhere.toString(),
            "backup",
            "verify",
            copy.toString(),
            "--output",
            "json"),
        4,
        "BACKUP_KEY_MISSING",
        "'keys' folder");
    assertThat(nowhere).as("looking for the key makes no data directory").doesNotExist();
  }

  @Test
  void aRestoreNeverTouchesWhatIsThere() throws Exception {
    String copy = projectAndCopy().toString();
    Path mine = Files.createDirectory(temp.resolve("meu"));

    assertRefused(
        run("backup", "restore", copy, "--into", mine.toString(), "--output", "json"),
        4,
        "FILE_EXISTS",
        "meu");
    assertRefused(
        run(
            "backup",
            "restore",
            copy,
            "--into",
            data.resolve("new").toString(),
            "--output",
            "json"),
        2,
        "VALIDATION_FAILED",
        "inside the data directory");
    assertRefused(
        run(
            "backup",
            "restore",
            copy,
            "--into",
            temp.resolve("no").resolve("way").toString(),
            "--output",
            "json"),
        3,
        "NOT_FOUND",
        "does not exist");
    assertRefused(
        run("backup", "restore", copy, "--output", "json"), 2, "VALIDATION_FAILED", "--into");
    assertThat(mine).isEmptyDirectory();
  }

  @Test
  void withoutDataThereIsNothingToCopyAndNothingIsCreated() {
    assertRefused(run("backup", "create", "--output", "json"), 3, "NOT_FOUND", "nothing to copy");
    assertThat(run("backup", "list").out()).contains("There is no copy in", "docgen backup create");
    assertRefused(
        run("backup", "verify", "--output", "json"), 3, "NOT_FOUND", "There is no copy in");
    Result nothing = run("backup");
    assertThat(nothing.exitCode()).isEqualTo(2);
    assertThat(nothing.err()).contains("create", "list", "verify", "restore");
    assertThat(data).doesNotExist();
  }

  @Test
  void aCopyIsNotMadeWhileAnotherProcessHasTheData() throws Exception {
    projectAndCopy();
    try (InProcessCore holder = InProcessCore.open(data)) {
      assertThat(holder.dataDirectory().root()).isEqualTo(data);
      assertRefused(
          runWithCore(data, "backup", "create", "--output", "json"),
          4,
          "INSTANCE_BUSY",
          "desktop app");
      assertThat(run("backup", "verify").exitCode()).as("checking needs no Core").isZero();
    }
    assertThat(files(data.resolve("backups"))).hasSize(1);
  }

  /** The refusal as a program reads it, which has the code, the reason and what to do. */
  private static void assertRefused(Result result, int exitCode, String code, String words) {
    assertThat(result.exitCode()).as(result.err()).isEqualTo(exitCode);
    JsonNode error = JSON.readTree(result.err()).path("error");
    assertThat(error.path("code").asString()).isEqualTo(code);
    assertThat(error.path("message").asString() + " " + error.path("hint").asString())
        .contains(words);
    assertThat(result.out()).isEmpty();
  }
}
