package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.persistence.BackupException.Reason;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Contents;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Description;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopy.Kind;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyStore.StoredKey;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.h2.api.ErrorCode;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Copies of the whole database: which there are, whether one can still be used, and how to put one
 * in a new data directory.
 *
 * <p>A copy is a zip with the database as DocGen keeps it, <strong>still encrypted</strong>, and a
 * small description. The key is never in it. So a copy opens only with the key of the data
 * directory it came from, which only opens in the same account of the same computer (ADR 0008, ADR
 * 0009): it brings back a damaged or deleted database, not a lost computer.
 *
 * <p>None of this needs a started Core, which could not start with a damaged database, and none of
 * it changes the data directory in use.
 */
public final class DatabaseCopies {

  /** Not the prefix of {@link MigrationBackup}, which deletes its old copies. */
  static final String PREFIX = "backup-docgen-";

  static final String SUFFIX = ".zip";
  static final String DATABASE_ENTRY = DatabaseSettings.DATABASE_NAME + ".mv.db";
  static final String DESCRIPTION_ENTRY = "docgen-backup.json";
  static final int FORMAT = 1;

  static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS");

  private static final Pattern NAME =
      Pattern.compile("(?:backup-)?docgen-(\\d{8}-\\d{9})-v([0-9.]+)\\.zip");
  private static final int DESCRIPTION_LIMIT = 64 * 1024;
  private static final JsonMapper JSON = JsonMapper.builder().build();

  /**
   * Reads every row of every table: that is how a damaged part of the file shows. The names are
   * written out because SQL is never put together from data; a test compares them with the schema.
   */
  static final List<String> EVERY_TABLE =
      List.of(
          "SELECT * FROM agent_activity",
          "SELECT * FROM analysis_report",
          "SELECT * FROM app_setting",
          "SELECT * FROM approval",
          "SELECT * FROM audit_event",
          "SELECT * FROM chat_message",
          "SELECT * FROM conversation",
          "SELECT * FROM document",
          "SELECT * FROM document_version",
          "SELECT * FROM domain_event",
          "SELECT * FROM execution",
          "SELECT * FROM execution_command",
          "SELECT * FROM execution_correction",
          "SELECT * FROM execution_file",
          "SELECT * FROM execution_log",
          "SELECT * FROM execution_operation",
          "SELECT * FROM execution_step",
          "SELECT * FROM knowledge_snapshot",
          "SELECT * FROM memory_index_term",
          "SELECT * FROM memory_note",
          "SELECT * FROM memory_source",
          "SELECT * FROM operation",
          "SELECT * FROM operation_metric",
          "SELECT * FROM plan",
          "SELECT * FROM plan_step",
          "SELECT * FROM project",
          "SELECT * FROM project_command",
          "SELECT * FROM project_command_policy",
          "SELECT * FROM project_setting",
          "SELECT * FROM requirement",
          "SELECT * FROM requirement_review",
          "SELECT * FROM requirement_sequence",
          "SELECT * FROM review",
          "SELECT * FROM review_finding",
          "SELECT * FROM task",
          "SELECT * FROM task_checkpoint",
          "SELECT * FROM task_transition",
          "SELECT * FROM usage_event");

  private DatabaseCopies() {}

  /** The copies in a folder, the newest first. Other files are not mentioned. */
  public static List<DatabaseCopy> list(Path folder) throws IOException {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    List<DatabaseCopy> copies = new ArrayList<>();
    try (Stream<Path> files = Files.list(folder)) {
      for (Path file : files.filter(path -> hasZipName(path)).toList()) {
        describe(file).ifPresent(copies::add);
      }
    }
    copies.sort(Comparator.comparing(DatabaseCopy::createdAt).reversed());
    return copies;
  }

  private static boolean hasZipName(Path path) {
    return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(SUFFIX)
        && Files.isRegularFile(path);
  }

  /**
   * What a file says about itself, without opening the database in it; nothing when it does not
   * look like a copy that DocGen made.
   */
  public static Optional<DatabaseCopy> describe(Path file) throws IOException {
    String fileName = file.getFileName().toString();
    Matcher name = NAME.matcher(fileName);
    boolean named = name.matches();
    try (ZipFile zip = new ZipFile(file.toFile())) {
      if (zip.getEntry(DATABASE_ENTRY) == null) {
        return Optional.empty();
      }
      Description description = description(file, zip);
      if (description != null) {
        return Optional.of(
            new DatabaseCopy(
                file,
                Kind.REQUESTED,
                description.createdAt(),
                Files.size(file),
                description.schemaVersion(),
                description));
      }
    } catch (IOException | BackupException e) {
      if (!named) {
        return Optional.empty();
      }
    }
    // One of DocGen by its name, even when it cannot be read: hiding it would not help.
    return named
        ? Optional.of(
            new DatabaseCopy(
                file,
                fileName.startsWith(PREFIX) ? Kind.REQUESTED : Kind.BEFORE_MIGRATION,
                LocalDateTime.parse(name.group(1), TIMESTAMP).toInstant(ZoneOffset.UTC),
                Files.size(file),
                name.group(2),
                null))
        : Optional.empty();
  }

  /** The description of a copy that the user asked for; null in one taken before a migration. */
  private static Description description(Path file, ZipFile zip) throws IOException {
    ZipEntry entry = zip.getEntry(DESCRIPTION_ENTRY);
    if (entry == null) {
      return null;
    }
    byte[] content;
    try (InputStream in = zip.getInputStream(entry)) {
      content = in.readNBytes(DESCRIPTION_LIMIT);
    }
    CRC32 crc = new CRC32();
    crc.update(content);
    try {
      JsonNode read = JSON.readTree(content);
      // First of all: the rest of another format may be anything.
      if (read.path("format").asInt(0) > FORMAT) {
        throw new BackupException(
            Reason.NOT_A_BACKUP, "A newer DocGen made " + file + ", in a format of its own.");
      }
      Description description = JSON.treeToValue(read, Description.class);
      if (crc.getValue() != entry.getCrc()
          || description.createdAt() == null
          || description.schemaVersion() == null
          || description.databaseSha256() == null) {
        throw damaged(file, null);
      }
      return description;
    } catch (JacksonException e) {
      throw damaged(file, e);
    }
  }

  /**
   * Opens a copy with the key of a data directory and reads it whole. The copy is opened in a
   * folder of its own and stays as it is.
   *
   * @throws BackupException when it cannot be used, and why
   */
  public static Contents verify(Path file, DataDirectory dataDirectory) throws IOException {
    String key = key(dataDirectory);
    try (WorkFolder work = WorkFolder.in(dataDirectory.root())) {
      extract(file, work.path());
      return examine(work.path(), key);
    }
  }

  /**
   * Puts a copy in a new data directory, with the same key, so that the other copies open there
   * too. The data directory in use stays as it is.
   *
   * @param folder where to create the data directory; nothing may be there yet
   * @throws BackupException when the copy cannot be used, or something is in {@code folder}
   */
  public static Contents restore(Path file, DataDirectory dataDirectory, Path folder)
      throws IOException {
    Path target = folder.toAbsolutePath().normalize();
    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new BackupException(Reason.FOLDER_EXISTS, target + " already exists.");
    }
    String key = key(dataDirectory);
    // Under another name until it is whole: half a data directory must not look like one.
    try (WorkFolder work = WorkFolder.in(target.getParent())) {
      DataDirectory restored = DataDirectory.ensureCreated(work.path());
      Path database = Files.createDirectory(restored.databaseDirectory());
      extract(file, database);
      Contents contents = examine(database, key);
      if (contents.newer()) {
        throw new BackupException(
            Reason.NOT_A_BACKUP,
            "A newer DocGen made it (schema version " + contents.schemaVersion() + ").");
      }
      DatabaseKeyStore.forPlatform(dataDirectory).giveTo(DatabaseKeyStore.forPlatform(restored));
      Files.move(work.path(), target);
      return contents;
    }
  }

  private static String key(DataDirectory dataDirectory) {
    return DatabaseKeyStore.forPlatform(dataDirectory)
        .load()
        .map(StoredKey::hex)
        .orElseThrow(() ->
            new BackupException(
                Reason.NO_KEY,
                "There is no database key in " + dataDirectory.keysDirectory() + "."));
  }

  /**
   * Makes the file of a copy.
   *
   * @param raw the copy as {@code BACKUP TO} wrote it
   * @param folder where to put the file; its name says when it was made
   */
  static DatabaseCopy make(
      Path raw, Path folder, Instant now, String application, DataDirectory dataDirectory)
      throws IOException {
    String key = key(dataDirectory);
    try (WorkFolder work = WorkFolder.in(dataDirectory.root())) {
      Extracted database = extract(raw, work.path());
      Contents contents;
      try {
        contents = examine(work.path(), key);
      } catch (BackupException e) {
        // The key is the one that the database is open with, whatever H2 makes of it.
        throw new BackupException(Reason.DAMAGED, "The database does not read whole.", e);
      }
      Description description =
          new Description(
              FORMAT,
              now,
              application,
              contents.schemaVersion(),
              contents.projects(),
              contents.tasks(),
              contents.notes(),
              database.bytes(),
              database.sha256());
      Path target =
          folder.resolve(
              PREFIX
                  + TIMESTAMP.format(now.atOffset(ZoneOffset.UTC))
                  + "-v"
                  + contents.schemaVersion()
                  + SUFFIX);
      Path partial = target.resolveSibling(target.getFileName() + ".partial");
      try {
        pack(work.path().resolve(DATABASE_ENTRY), description, partial);
        // What is on the disk now, and not what was meant to be written.
        if (!read(partial).equals(database)) {
          throw new BackupException(Reason.DAMAGED, "The copy does not read back as written.");
        }
        Files.move(partial, target);
      } finally {
        Files.deleteIfExists(partial);
      }
      return new DatabaseCopy(
          target, Kind.REQUESTED, now, Files.size(target), contents.schemaVersion(), description);
    }
  }

  private static void pack(Path database, Description description, Path partial)
      throws IOException {
    DatabaseKeyStore.createPrivateFile(partial);
    try (FileChannel channel = FileChannel.open(partial, StandardOpenOption.WRITE);
        ZipOutputStream zip = new ZipOutputStream(Channels.newOutputStream(channel))) {
      zip.setLevel(Deflater.NO_COMPRESSION); // Encrypted bytes do not get smaller.
      zip.putNextEntry(new ZipEntry(DESCRIPTION_ENTRY));
      zip.write(JSON.writeValueAsBytes(description));
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry(DATABASE_ENTRY));
      Files.copy(database, zip);
      zip.closeEntry();
      zip.finish();
      channel.force(true);
    }
  }

  /** The database of a copy, as bytes. */
  private record Extracted(long bytes, String sha256) {}

  private static Extracted extract(Path file, Path folder) throws IOException {
    return copy(file, folder.resolve(DATABASE_ENTRY));
  }

  private static Extracted read(Path file) throws IOException {
    return copy(file, null);
  }

  /**
   * Reads the database of a copy whole, into {@code target} when there is one, and compares it with
   * what the zip and the description say of it.
   */
  private static Extracted copy(Path file, Path target) throws IOException {
    try (ZipFile zip = new ZipFile(file.toFile())) {
      ZipEntry entry = zip.getEntry(DATABASE_ENTRY);
      if (entry == null) {
        throw new BackupException(Reason.NOT_A_BACKUP, file + " is not a copy that DocGen made.");
      }
      Description description = description(file, zip);
      if (target != null && target.toFile().getParentFile().getUsableSpace() < entry.getSize()) {
        throw new BackupException(
            Reason.NO_SPACE, "The disk of " + target.getParent() + " has no room for the copy.");
      }
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      CRC32 crc = new CRC32();
      long bytes;
      try (InputStream in =
              new CheckedInputStream(
                  new DigestInputStream(zip.getInputStream(entry), digest), crc);
          OutputStream out =
              target == null
                  ? OutputStream.nullOutputStream()
                  : Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
        bytes = in.transferTo(out);
      }
      Extracted found = new Extracted(bytes, HexFormat.of().formatHex(digest.digest()));
      if (crc.getValue() != entry.getCrc()
          || bytes != entry.getSize()
          || description != null
              && !found.equals(
                  new Extracted(description.databaseBytes(), description.databaseSha256()))) {
        throw damaged(file, null);
      }
      return found;
    } catch (ZipException e) {
      throw damaged(file, e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every Java has SHA-256", e);
    }
  }

  private static BackupException damaged(Path file, Throwable cause) {
    return new BackupException(
        Reason.DAMAGED, file + " is damaged: it is not the file that DocGen wrote.", cause);
  }

  /** Opens the database in a folder without changing it, and reads all of it. */
  private static Contents examine(Path folder, String key) throws IOException {
    if (!DatabaseEncryption.isEncrypted(folder.resolve(DATABASE_ENTRY))) {
      throw new BackupException(
          Reason.NOT_A_BACKUP, "The database in the copy is not one that DocGen encrypted.");
    }
    try (Connection connection = open(folder, key)) {
      long rows = 0;
      long projects = 0;
      long tasks = 0;
      long notes = 0;
      Set<String> tables = tables(connection);
      for (String query : EVERY_TABLE) {
        String table = query.substring(query.lastIndexOf(' ') + 1);
        // A copy made before a migration does not have the tables that the migration created.
        long count = tables.contains(table) ? readAll(connection, query) : 0;
        rows += count;
        switch (table) {
          case "project" -> projects = count;
          case "task" -> tasks = count;
          case "memory_note" -> notes = count;
          default -> {}
        }
      }
      // The same connection: Flyway would trim the space at the end of the password.
      SchemaStatus schema =
          SchemaStatus.of(
              Flyway.configure()
                  .dataSource(new SingleConnectionDataSource(connection, true))
                  .load());
      if (schema.version() == null) {
        throw new BackupException(Reason.DAMAGED, "The database in the copy has no tables.");
      }
      return new Contents(
          schema.version(), schema.newer(), projects, writable(connection), tasks, notes, rows);
    } catch (SQLException | FlywayException e) {
      throw new BackupException(Reason.DAMAGED, "The database in the copy cannot be read.", e);
    }
  }

  /**
   * Opens it with the key. From here on the key is known to be the right one: H2 gives the same
   * error for a wrong key and for damage that it finds later.
   */
  private static Connection open(Path folder, String key) throws SQLException {
    try {
      return DriverManager.getConnection(
          DatabaseSettings.copyUrl(folder), DatabaseSettings.USER, DatabaseSettings.password(key));
    } catch (SQLException e) {
      if (e.getErrorCode() == ErrorCode.FILE_ENCRYPTION_ERROR_1) {
        throw new BackupException(
            Reason.OTHER_KEY, "The key of this data directory does not open the copy.", e);
      }
      throw e;
    }
  }

  private static Set<String> tables(Connection connection) throws SQLException {
    Set<String> names = new HashSet<>();
    try (Statement statement = connection.createStatement();
        ResultSet found =
            statement.executeQuery(
                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC'")) {
      while (found.next()) {
        names.add(found.getString(1).toLowerCase(Locale.ROOT));
      }
    }
    return names;
  }

  private static long writable(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet found =
            statement.executeQuery("SELECT COUNT(*) FROM project WHERE repository_write_allowed")) {
      found.next();
      return found.getLong(1);
    }
  }

  private static long readAll(Connection connection, String query) throws SQLException {
    long rows = 0;
    try (Statement statement = connection.createStatement();
        ResultSet found = statement.executeQuery(query)) {
      int columns = found.getMetaData().getColumnCount();
      while (found.next()) {
        rows++;
        for (int column = 1; column <= columns; column++) {
          // Long texts are kept apart from their row, and only reading them shows damage there.
          if (found.getObject(column) instanceof Clob text) {
            try (Reader reader = text.getCharacterStream()) {
              reader.transferTo(Writer.nullWriter());
            } catch (IOException e) {
              throw new SQLException("A text of the copy cannot be read", e);
            }
          }
        }
      }
    }
    return rows;
  }
}
