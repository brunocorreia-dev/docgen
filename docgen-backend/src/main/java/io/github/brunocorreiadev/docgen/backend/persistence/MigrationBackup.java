package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

/**
 * Backs up the database before Flyway applies a pending migration (ADR 0003, risk R-09).
 *
 * <p>The copy is taken with H2's {@code BACKUP TO}, which is consistent while the database is open.
 * A new database (no migration applied yet) needs no copy. If the copy fails, the migration does
 * not run and the application does not start: nothing is changed without a way back.
 */
public final class MigrationBackup implements FlywayMigrationStrategy {

  /** How many copies are kept; older ones are deleted after a new one is taken. */
  public static final int RETAINED_BACKUPS = 5;

  static final String PREFIX = "docgen-";
  static final String SUFFIX = ".zip";

  private static final Logger log = LoggerFactory.getLogger(MigrationBackup.class);
  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS").withZone(ZoneOffset.UTC);

  private final Path backupsDirectory;
  private final Clock clock;

  public MigrationBackup(DataDirectory dataDirectory, Clock clock) {
    this(dataDirectory.backupsDirectory(), clock);
  }

  MigrationBackup(Path backupsDirectory, Clock clock) {
    this.backupsDirectory = Objects.requireNonNull(backupsDirectory, "backupsDirectory");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public void migrate(Flyway flyway) {
    MigrationInfoService info = flyway.info();
    MigrationInfo current = info.current();
    MigrationInfo[] pending = info.pending();
    if (current != null && pending.length > 0) {
      Path copy = backup(flyway.getConfiguration().getDataSource(), current);
      log.info("Database backed up to {} before {} pending migration(s)", copy, pending.length);
    }
    flyway.migrate();
  }

  Path backup(DataSource dataSource, MigrationInfo current) {
    try {
      Files.createDirectories(backupsDirectory);
      Path target =
          backupsDirectory.resolve(
              PREFIX
                  + TIMESTAMP.format(clock.instant())
                  + "-v"
                  + current.getVersion().getVersion()
                  + SUFFIX);
      // The file name is a bind parameter: H2 reads it as an expression, so no SQL is built from
      // it.
      try (Connection connection = dataSource.getConnection();
          PreparedStatement statement = connection.prepareStatement("BACKUP TO ?")) {
        statement.setString(1, target.toAbsolutePath().toString());
        statement.execute();
      }
      deleteOldBackups();
      return target;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not back up the database before migrating", e);
    } catch (SQLException e) {
      throw new IllegalStateException("Could not back up the database before migrating", e);
    }
  }

  /** Backup file names, oldest first (the timestamp in the name sorts chronologically). */
  List<Path> backups() throws IOException {
    if (!Files.isDirectory(backupsDirectory)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(backupsDirectory)) {
      return files
          .filter(Files::isRegularFile)
          .filter(path -> {
            String name = path.getFileName().toString();
            return name.startsWith(PREFIX) && name.endsWith(SUFFIX);
          })
          .sorted()
          .toList();
    }
  }

  private void deleteOldBackups() throws IOException {
    List<Path> backups = backups();
    for (Path old : backups.subList(0, Math.max(0, backups.size() - RETAINED_BACKUPS))) {
      Files.deleteIfExists(old);
    }
  }
}
