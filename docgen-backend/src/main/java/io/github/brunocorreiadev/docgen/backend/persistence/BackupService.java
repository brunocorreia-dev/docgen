package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.persistence.BackupException.Reason;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;

/**
 * Copies the open database when the user asks for it.
 *
 * <p>The files of an open database are never copied as files, which could give half a change: H2
 * writes a consistent copy with {@code BACKUP TO}, as before a migration ({@link MigrationBackup}).
 * The copy is opened with its key and read whole before it gets its name, so a file with that name
 * is one that works.
 */
@Service
public class BackupService {

  private final DataSource dataSource;
  private final DataDirectory dataDirectory;
  private final Clock clock;

  BackupService(DataSource dataSource, DataDirectory dataDirectory, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /**
   * @param folder where to put the copy; the one of the data directory when it is null
   * @param application version of this DocGen, which goes into the description
   * @throws BackupException when there is no room, or the database does not read whole
   */
  public DatabaseCopy create(Path folder, String application) throws IOException {
    ThreadGuard.requireNotUiThread("copy the database");
    Instant now = clock.instant();
    Path target = folder;
    if (target == null) {
      target = Files.createDirectories(dataDirectory.backupsDirectory());
    }
    long size = Files.size(DatabaseSettings.databaseFile(dataDirectory));
    // The copy of H2, the database in it, and the file, which may be on another disk.
    if (Files.getFileStore(dataDirectory.root()).getUsableSpace() < 3 * size
        || Files.getFileStore(target).getUsableSpace() < size) {
      throw new BackupException(Reason.NO_SPACE, "The disk has no room to copy the database.");
    }
    try (WorkFolder work = WorkFolder.in(dataDirectory.root())) {
      Path raw = work.path().resolve("copy.zip");
      try (Connection connection = dataSource.getConnection();
          PreparedStatement copy = connection.prepareStatement("BACKUP TO ?")) {
        // A bind parameter: no SQL is built from a path.
        copy.setString(1, raw.toAbsolutePath().toString());
        copy.execute();
      } catch (SQLException e) {
        throw new BackupException(Reason.DAMAGED, "The database could not be copied.", e);
      }
      return DatabaseCopies.make(raw, target, now, application, dataDirectory);
    }
  }
}
