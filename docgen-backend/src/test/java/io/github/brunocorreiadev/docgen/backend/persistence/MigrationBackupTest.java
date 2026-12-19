package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.zip.ZipFile;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A database at the current schema (the latest migration, with data) receives the "next release's"
 * migration: it must be backed up first, keep its data, and not migrate when the backup fails.
 */
class MigrationBackupTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);

  @TempDir Path temp;

  private JdbcDataSource dataSource;
  private Path backups;

  /** Backup name for the schema version the application ships, so a new migration needs no edit. */
  private String currentBackup;

  @BeforeEach
  void createDatabaseAtCurrentVersion() {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:file:" + temp.resolve("db/docgen").toString().replace('\\', '/'));
    dataSource.setUser("sa");
    backups = temp.resolve("backups");

    MigrationBackup strategy = new MigrationBackup(backups, CLOCK);
    Flyway current = flyway("classpath:db/migration");
    strategy.migrate(current);
    currentBackup = "docgen-20261210-120000000-v" + current.info().current().getVersion() + ".zip";
    new JdbcTemplate(dataSource)
        .update(
            "INSERT INTO app_setting (setting_key, setting_value) VALUES ('ui.language', 'en')");
    assertThat(backups).as("a new database is not backed up").doesNotExist();
  }

  @Test
  void backsUpBeforeAPendingMigrationAndKeepsTheData() throws IOException {
    new MigrationBackup(backups, CLOCK)
        .migrate(flyway("classpath:db/migration", "classpath:db/test-migration"));

    Path backup = backups.resolve(currentBackup);
    assertThat(backup).isRegularFile();
    try (ZipFile zip = new ZipFile(backup.toFile())) {
      assertThat(zip.stream()).anyMatch(entry -> entry.getName().endsWith(".mv.db"));
    }
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    assertThat(jdbc.queryForObject("SELECT setting_value FROM app_setting", String.class))
        .isEqualTo("en");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM backup_probe", Integer.class)).isZero();
  }

  @Test
  void treatsTheBackupPathAsDataNotSql() {
    Path hostile = temp.resolve("it's'; DROP TABLE app_setting; --");

    new MigrationBackup(hostile, CLOCK)
        .migrate(flyway("classpath:db/migration", "classpath:db/test-migration"));

    assertThat(hostile.resolve(currentBackup)).isRegularFile();
    assertThat(
            new JdbcTemplate(dataSource)
                .queryForObject("SELECT setting_value FROM app_setting", String.class))
        .isEqualTo("en");
  }

  @Test
  void keepsOnlyTheNewestBackups() throws IOException {
    Files.createDirectories(backups);
    for (int i = 0; i < 6; i++) {
      Files.writeString(backups.resolve("docgen-2026010" + i + "-000000000-v1.zip"), "old");
    }
    Path unrelated = Files.writeString(backups.resolve("notes.txt"), "mine");

    new MigrationBackup(backups, CLOCK)
        .migrate(flyway("classpath:db/migration", "classpath:db/test-migration"));

    assertThat(new MigrationBackup(backups, CLOCK).backups())
        .hasSize(MigrationBackup.RETAINED_BACKUPS)
        .last()
        .isEqualTo(backups.resolve(currentBackup));
    assertThat(backups.resolve("docgen-20260100-000000000-v1.zip")).doesNotExist();
    assertThat(unrelated).exists();
  }

  @Test
  void doesNotMigrateWhenTheBackupFails() throws IOException {
    Files.writeString(backups, "a file where the backup directory should be");
    Flyway next = flyway("classpath:db/migration", "classpath:db/test-migration");

    assertThatThrownBy(() -> new MigrationBackup(backups, CLOCK).migrate(next))
        .isInstanceOf(UncheckedIOException.class);
    assertThat(next.info().pending()).hasSize(1);
  }

  private Flyway flyway(String... locations) {
    return Flyway.configure().dataSource(dataSource).locations(locations).load();
  }
}
