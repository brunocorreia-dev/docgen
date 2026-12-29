package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.persistence.BackupException.Reason;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Contents;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Description;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Kind;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/** What a copy of the database holds, when it can be used, and how it comes back. */
class DatabaseCopiesTest {

  private static final String MARKER = "MARCADOR-CONFIDENCIAL-41c7e2";

  /** Long enough for H2 to keep it apart from its row. */
  private static final int LONG_TEXT = 300_000;

  @TempDir Path temp;
  private Path data;

  @BeforeEach
  void chooseTheDataDirectory() {
    data = temp.resolve("dados do usuário");
  }

  private DataDirectory directory() throws IOException {
    return DataDirectory.ensureCreated(data);
  }

  /** One project with one note, the text of which is random: it compresses badly, as real data. */
  private static void fill(JdbcTemplate jdbc) {
    jdbc.update(
        "INSERT INTO project (id, name, repository_path, repository_write_allowed, created_at,"
            + " updated_at, version) VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP,"
            + " CURRENT_TIMESTAMP, 0)",
        UUID.randomUUID(),
        MARKER,
        "/" + MARKER);
    byte[] random = new byte[LONG_TEXT / 2];
    new Random(7).nextBytes(random);
    jdbc.update(
        "INSERT INTO memory_note (id, store, state, category, title, title_key, body, origin,"
            + " managed, written_hash, body_hash, term_count, created_at, updated_at, version)"
            + " VALUES (?, 'INTERNAL', 'ACTIVE', 'DECISION', ?, ?, ?, 'USER', TRUE, ?, ?, 1,"
            + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
        UUID.randomUUID(),
        MARKER,
        MARKER,
        MARKER + HexFormat.of().formatHex(random),
        "0".repeat(64),
        "0".repeat(64));
  }

  /** A data directory with some data and a copy of it. */
  private DatabaseCopy copyOfSomeData() throws IOException {
    try (BackendContext backend = BackendContext.start(data)) {
      fill(backend.bean(JdbcTemplate.class));
      return backend.bean(BackupService.class).create(null, "9.9.9");
    }
  }

  private static byte[] entry(Path zip, String name) throws IOException {
    try (ZipFile file = new ZipFile(zip.toFile());
        InputStream in = file.getInputStream(file.getEntry(name))) {
      return in.readAllBytes();
    }
  }

  private Path zipOf(Map<String, byte[]> entries) throws IOException {
    Path zip = Files.createTempFile(temp, "copy", ".zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        out.putNextEntry(new ZipEntry(entry.getKey()));
        out.write(entry.getValue());
        out.closeEntry();
      }
    }
    return zip;
  }

  /** Every file below a folder with the hash of its content. */
  private static Map<String, String> state(Path folder) throws Exception {
    Map<String, String> files = new TreeMap<>();
    try (Stream<Path> found = Files.walk(folder)) {
      for (Path file : found.filter(Files::isRegularFile).toList()) {
        files.put(
            folder.relativize(file).toString(),
            HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));
      }
    }
    return files;
  }

  private static List<String> names(Path folder) throws IOException {
    try (Stream<Path> files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).sorted().toList();
    }
  }

  @Test
  void aCopyIsTheDatabaseStillEncryptedAndNumbersAboutIt() throws Exception {
    DatabaseCopy copy = copyOfSomeData();

    assertThat(copy.file().getParent()).isEqualTo(directory().backupsDirectory());
    assertThat(copy.file().getFileName().toString())
        .matches("backup-docgen-\\d{8}-\\d{9}-v\\d+\\.zip");
    assertThat(copy.kind()).isEqualTo(Kind.REQUESTED);
    try (ZipFile zip = new ZipFile(copy.file().toFile())) {
      assertThat(zip.stream().map(ZipEntry::getName))
          .containsExactly("docgen-backup.json", "docgen.mv.db");
    }
    byte[] database = entry(copy.file(), "docgen.mv.db");
    assertThat(new String(database, 0, 10, StandardCharsets.US_ASCII)).isEqualTo("H2encrypt\n");
    String description =
        new String(entry(copy.file(), "docgen-backup.json"), StandardCharsets.UTF_8);
    assertThat(description).contains("\"projects\":1", "\"notes\":1", "\"application\":\"9.9.9\"");
    String key = DatabaseKeyStore.forPlatform(directory()).load().orElseThrow().hex();
    assertThat(new String(Files.readAllBytes(copy.file()), StandardCharsets.ISO_8859_1))
        .doesNotContain(MARKER, key, data.getFileName().toString());
    assertThat(names(data)).noneMatch(name -> name.startsWith(WorkFolder.PREFIX));
  }

  @Test
  void onlyTheUserReadsTheFile() throws Exception {
    assumeTrue(Files.getFileStore(temp).supportsFileAttributeView("posix"));

    DatabaseCopy copy = copyOfSomeData();

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(copy.file())))
        .isEqualTo("rw-------");
  }

  @Test
  void verifyingReadsTheCopyWholeAndLeavesEverythingAsItWas() throws Exception {
    DatabaseCopy copy = copyOfSomeData();
    Map<String, String> before = state(data);

    Contents contents = DatabaseCopies.verify(copy.file(), directory());

    assertThat(contents.schemaVersion()).isEqualTo(copy.schemaVersion());
    assertThat(contents.newer()).isFalse();
    assertThat(contents.projects()).isEqualTo(1);
    assertThat(contents.writableProjects()).isZero();
    assertThat(contents.notes()).isEqualTo(1);
    assertThat(contents.tasks()).isZero();
    assertThat(contents.rows()).isGreaterThanOrEqualTo(2);
    assertThat(state(data)).isEqualTo(before);
  }

  /** A change that is not finished must not be in the copy, nor any half of it. */
  @Test
  void aCopyTakenInTheMiddleOfAChangeHasNothingOfIt() throws Exception {
    DatabaseCopy copy;
    try (BackendContext backend = BackendContext.start(data)) {
      fill(backend.bean(JdbcTemplate.class));
      try (Connection changing = backend.bean(DataSource.class).getConnection()) {
        changing.setAutoCommit(false);
        try (PreparedStatement insert =
            changing.prepareStatement(
                "INSERT INTO project (id, name, repository_path, repository_write_allowed,"
                    + " created_at, updated_at, version) VALUES (?, 'half', '/half', FALSE,"
                    + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)")) {
          insert.setObject(1, UUID.randomUUID());
          insert.executeUpdate();
        }
        copy = backend.bean(BackupService.class).create(null, "9.9.9");
        changing.rollback();
      }
    }

    assertThat(DatabaseCopies.verify(copy.file(), directory()).projects()).isEqualTo(1);
  }

  @Test
  void aCopyGoesWhereTheUserWantsIt() throws Exception {
    Path elsewhere = Files.createDirectory(temp.resolve("outro disco"));

    try (BackendContext backend = BackendContext.start(data)) {
      BackupService backups = backend.bean(BackupService.class);
      DatabaseCopy copy = backups.create(elsewhere, "9.9.9");

      assertThat(copy.file().getParent()).isEqualTo(elsewhere);
      assertThat(directory().backupsDirectory()).doesNotExist();
      assertThatThrownBy(() -> backups.create(temp.resolve("nowhere"), "9.9.9"))
          .isInstanceOf(IOException.class);
      assertThat(temp.resolve("nowhere")).doesNotExist();
    }
  }

  @Test
  void theListHasBothKindsOfCopyAndNothingElse() throws Exception {
    DatabaseCopy newest = copyOfSomeData();
    Path backups = directory().backupsDirectory();
    byte[] database = entry(newest.file(), "docgen.mv.db");
    Files.move(
        zipOf(Map.of("docgen.mv.db", database)),
        backups.resolve("docgen-20260102-030405006-v9.zip"));
    Files.writeString(backups.resolve("backup-docgen-20260101-000000000-v9.zip"), "cut in half");
    Files.move(zipOf(Map.of("photo.jpg", new byte[1])), backups.resolve("photos.zip"));
    Files.writeString(backups.resolve("notes.txt"), "mine");
    Files.writeString(backups.resolve("no-zip-at-all.zip"), "mine");

    List<DatabaseCopy> copies = DatabaseCopies.list(backups);

    assertThat(copies)
        .extracting(DatabaseCopy::kind)
        .containsExactly(Kind.REQUESTED, Kind.BEFORE_MIGRATION, Kind.REQUESTED);
    assertThat(copies.getFirst()).isEqualTo(newest);
    assertThat(copies.get(1).createdAt()).isEqualTo("2026-01-02T03:04:05.006Z");
    assertThat(copies.get(1).schemaVersion()).isEqualTo("9");
    assertThat(copies.get(1).description()).isNull();
    assertThat(DatabaseCopies.list(temp.resolve("nowhere"))).isEmpty();
  }

  @Test
  void aCopyThatIsNotAsItWasWrittenIsRefused() throws Exception {
    Path copy = copyOfSomeData().file();
    byte[] whole = Files.readAllBytes(copy);
    byte[] oneBit = whole.clone();
    oneBit[whole.length / 2] ^= 1;
    byte[] description = entry(copy, "docgen-backup.json");
    byte[] otherDatabase = entry(copy, "docgen.mv.db");
    otherDatabase[otherDatabase.length / 2] ^= 1;

    refused(Files.write(temp.resolve("bit.zip"), oneBit), Reason.DAMAGED);
    refused(
        Files.write(temp.resolve("half.zip"), java.util.Arrays.copyOf(whole, whole.length / 2)),
        Reason.DAMAGED);
    byte[] incomplete =
        new String(description, StandardCharsets.UTF_8)
            .replace("databaseSha256", "databaseSha257")
            .getBytes(StandardCharsets.UTF_8);
    refused(
        zipOf(
            Map.of("docgen-backup.json", incomplete, "docgen.mv.db", entry(copy, "docgen.mv.db"))),
        Reason.DAMAGED);
    // The zip is right about its own bytes, and only the description tells.
    refused(
        zipOf(Map.of("docgen-backup.json", description, "docgen.mv.db", otherDatabase)),
        Reason.DAMAGED);
  }

  @Test
  void aFileThatIsNoCopyOfDocGenIsRefused() throws Exception {
    copyOfSomeData();

    refused(zipOf(Map.of("photo.jpg", new byte[1])), Reason.NOT_A_BACKUP);
    refused(
        zipOf(Map.of("docgen.mv.db", "H:2,block:3 in the clear".getBytes())), Reason.NOT_A_BACKUP);
    refused(
        zipOf(
            Map.of("docgen-backup.json", "{\"format\":2}".getBytes(), "docgen.mv.db", new byte[1])),
        Reason.NOT_A_BACKUP);
    refused(
        zipOf(Map.of("../docgen.mv.db", "H2encrypt\n".getBytes(), "x/docgen.mv.db", new byte[1])),
        Reason.NOT_A_BACKUP);
    assertThatThrownBy(() -> DatabaseCopies.verify(temp.resolve("nothing.zip"), directory()))
        .isInstanceOf(IOException.class);
  }

  private void refused(Path file, Reason reason) throws Exception {
    Map<String, String> before = state(data);

    assertThatThrownBy(() -> DatabaseCopies.verify(file, directory()))
        .isInstanceOfSatisfying(
            BackupException.class,
            refusal -> assertThat(refusal.reason()).as(refusal.getMessage()).isEqualTo(reason));
    assertThatThrownBy(() -> DatabaseCopies.restore(file, directory(), temp.resolve("never made")))
        .isInstanceOf(BackupException.class);

    assertThat(temp.resolve("never made")).doesNotExist();
    assertThat(names(temp)).noneMatch(name -> name.startsWith(WorkFolder.PREFIX));
    assertThat(state(data)).isEqualTo(before);
  }

  /**
   * Garbage in one part of the file after another, in a zip that says that this is how it was. Some
   * parts are not in use. Where H2 looks first the file is like one with another key, and the rest
   * is reported as damage, whatever H2 thinks of it.
   */
  @Test
  void aDatabaseThatDoesNotReadWholeIsNoticed() throws Exception {
    byte[] database = entry(copyOfSomeData().file(), "docgen.mv.db");
    byte[] garbage = new byte[database.length / 24 / 4096 * 4096 + 4096];
    new Random(11).nextBytes(garbage);
    int noticed = 0;
    for (int start = 4096; start + garbage.length < database.length; start += garbage.length) {
      byte[] damaged = database.clone();
      System.arraycopy(garbage, 0, damaged, start, garbage.length);
      try {
        DatabaseCopies.verify(zipOf(Map.of("docgen.mv.db", damaged)), directory());
      } catch (BackupException refusal) {
        assertThat(refusal.reason())
            .as("damage at %d", start)
            .isIn(Reason.DAMAGED, Reason.OTHER_KEY);
        noticed += refusal.reason() == Reason.DAMAGED ? 1 : 0;
      }
    }
    assertThat(noticed).isPositive();
  }

  @Test
  void onlyTheKeyOfItsDataDirectoryOpensACopy() throws Exception {
    Path copy = copyOfSomeData().file();
    data = temp.resolve("another computer");
    try (BackendContext backend = BackendContext.start(data)) {
      assertThat(backend.bean(DataDirectory.class).root()).isEqualTo(data);
    }

    refused(copy, Reason.OTHER_KEY);

    data = Files.createDirectory(temp.resolve("without a key"));
    refused(copy, Reason.NO_KEY);
    assertThat(data).as("no key is made to look for one").isEmptyDirectory();
  }

  @Test
  void aCopyComesBackInANewFolderThatOpensTheOtherCopiesToo() throws Exception {
    DatabaseCopy copy = copyOfSomeData();
    Path restored = temp.resolve("restaurado");
    Map<String, String> before = state(data);

    Contents contents = DatabaseCopies.restore(copy.file(), directory(), restored);

    assertThat(contents).isEqualTo(DatabaseCopies.verify(copy.file(), directory()));
    assertThat(state(data)).as("the data in use").isEqualTo(before);
    assertThat(names(temp)).noneMatch(name -> name.startsWith(WorkFolder.PREFIX));
    assertThat(names(restored)).containsExactly("database", "keys");
    DataDirectory other = DataDirectory.ensureCreated(restored);
    assertThat(DatabaseCopies.verify(copy.file(), other)).isEqualTo(contents);
    if (Files.getFileStore(temp).supportsFileAttributeView("posix")) {
      Path key = other.keysDirectory().resolve(DatabaseKeyStore.FILE_NAME);
      assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(key)))
          .isEqualTo("rw-------");
    }
    try (BackendContext backend = BackendContext.start(restored)) {
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT name FROM project", String.class))
          .isEqualTo(MARKER);
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT LENGTH(body) FROM memory_note", Integer.class))
          .isEqualTo(MARKER.length() + LONG_TEXT);
    }
  }

  @Test
  void nothingIsEverRestoredOverSomethingElse() throws Exception {
    Path copy = copyOfSomeData().file();
    Path mine = Files.createDirectory(temp.resolve("mine"));
    Map<String, String> before = state(data);

    for (Path taken : List.of(mine, data, Files.createFile(temp.resolve("file")))) {
      assertThatThrownBy(() -> DatabaseCopies.restore(copy, directory(), taken))
          .isInstanceOfSatisfying(
              BackupException.class,
              refusal -> assertThat(refusal.reason()).isEqualTo(Reason.FOLDER_EXISTS));
    }

    assertThat(mine).isEmptyDirectory();
    assertThat(state(data)).isEqualTo(before);
  }

  /** The copy that DocGen takes by itself before it changes the database of an older release. */
  @Test
  void aCopyOfAnOlderReleaseComesBackAndIsBroughtUpToDate() throws Exception {
    Path old = beforeMigration("7", "classpath:db/migration");

    Contents contents = DatabaseCopies.verify(old, directory());
    assertThat(contents.schemaVersion()).isEqualTo("7");
    assertThat(contents.newer()).isFalse();
    assertThat(contents.projects()).isEqualTo(1);

    Path restored = temp.resolve("restored");
    DatabaseCopies.restore(old, directory(), restored);
    try (BackendContext backend = BackendContext.start(restored)) {
      assertThat(backend.bean(SchemaService.class).status().pending()).isZero();
      assertThat(
              backend
                  .bean(JdbcTemplate.class)
                  .queryForObject("SELECT name FROM project", String.class))
          .isEqualTo(MARKER);
    }
  }

  @Test
  void aCopyOfANewerReleaseIsRecognizedAndNotRestored() throws Exception {
    Path newer = beforeMigration("latest", "classpath:db/migration", "classpath:db/test-migration");

    assertThat(DatabaseCopies.verify(newer, directory()).newer()).isTrue();
    assertThatThrownBy(() -> DatabaseCopies.restore(newer, directory(), temp.resolve("restored")))
        .isInstanceOf(BackupException.class)
        .hasMessageContaining("newer DocGen");
    assertThat(temp.resolve("restored")).doesNotExist();
  }

  /** A database with the migrations up to {@code version}, and the copy H2 makes of it. */
  private Path beforeMigration(String version, String... locations) throws IOException {
    DataDirectory directory = directory();
    JdbcDataSource source = new JdbcDataSource();
    source.setURL(DatabaseSettings.jdbcUrl(directory));
    source.setUser(DatabaseSettings.USER);
    source.setPassword(
        DatabaseSettings.password(DatabaseKeyStore.forPlatform(directory).loadOrCreate().hex()));
    Flyway flyway =
        Flyway.configure().dataSource(source).locations(locations).target(version).load();
    flyway.migrate();
    fill(new JdbcTemplate(source));
    Clock clock = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);
    return new MigrationBackup(directory, clock).backup(source, flyway.info().current());
  }

  /** A new migration that creates a table must also add it to what a verification reads. */
  @Test
  void everyTableOfTheSchemaIsRead() throws Exception {
    try (BackendContext backend = BackendContext.start(data)) {
      List<String> tables =
          backend
              .bean(JdbcTemplate.class)
              .queryForList(
                  "SELECT 'SELECT * FROM ' || LOWER(TABLE_NAME) FROM INFORMATION_SCHEMA.TABLES"
                      + " WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME <> 'flyway_schema_history'",
                  String.class);

      assertThat(DatabaseCopies.EVERY_TABLE).containsExactlyInAnyOrderElementsOf(tables);
    }
  }

  /** A process that was killed left its work behind; another one may be at work right now. */
  @Test
  void whatAKilledProcessLeftIsRemovedByTheNextCopy() throws Exception {
    copyOfSomeData();
    Path old = Files.createDirectory(data.resolve(WorkFolder.PREFIX + "old"));
    Files.writeString(old.resolve("docgen.mv.db"), "left behind");
    Files.setLastModifiedTime(old, FileTime.from(Instant.now().minus(Duration.ofDays(2))));
    Path recent = Files.createDirectory(data.resolve(WorkFolder.PREFIX + "recent"));
    Path mine = Files.createDirectory(data.resolve("mine"));
    Files.setLastModifiedTime(mine, FileTime.from(Instant.now().minus(Duration.ofDays(2))));

    try (BackendContext backend = BackendContext.start(data)) {
      backend.bean(BackupService.class).create(null, "9.9.9");
    }

    assertThat(old).doesNotExist();
    assertThat(recent).exists();
    assertThat(mine).exists();
  }

  /** The numbers of the description cannot be used to put a name or a path in it. */
  @Test
  void theDescriptionHasNoPlaceForPrivateText() {
    List<String> texts =
        Stream.of(Description.class.getRecordComponents())
            .filter(part -> part.getType() == String.class)
            .map(part -> part.getName())
            .toList();

    assertThat(texts).containsExactly("application", "schemaVersion", "databaseSha256");
    assertThat(Collections.frequency(texts, "application")).isEqualTo(1);
  }
}
