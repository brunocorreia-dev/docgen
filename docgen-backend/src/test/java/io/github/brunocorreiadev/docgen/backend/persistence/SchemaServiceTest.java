package io.github.brunocorreiadev.docgen.backend.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchemaServiceTest {

  @TempDir Path temp;

  private JdbcDataSource dataSource;

  @BeforeEach
  void createDatabase() {
    dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:file:" + temp.resolve("docgen").toString().replace('\\', '/'));
    dataSource.setUser("sa");
  }

  @Test
  void aDatabaseWithEveryMigrationIsUpToDate() {
    Flyway flyway = flyway("classpath:db/migration");
    flyway.migrate();

    SchemaStatus status = new SchemaService(flyway).status();

    assertThat(status.version()).matches("[1-9][0-9]*");
    assertThat(status.pending()).isZero();
    assertThat(status.newer()).isFalse();
  }

  @Test
  void aNewDatabaseHasNoVersionAndEveryMigrationPending() {
    SchemaStatus status = new SchemaService(flyway("classpath:db/migration")).status();

    assertThat(status.version()).isNull();
    assertThat(status.pending()).isPositive();
    assertThat(status.newer()).isFalse();
  }

  /** The user went back to an older DocGen: the database has a migration it does not know. */
  @Test
  void aDatabaseWrittenByANewerReleaseIsRecognized() {
    flyway("classpath:db/migration", "classpath:db/test-migration").migrate();

    SchemaStatus status = new SchemaService(flyway("classpath:db/migration")).status();

    assertThat(status.newer()).isTrue();
    assertThat(status.pending()).isZero();
  }

  private Flyway flyway(String... locations) {
    return Flyway.configure().dataSource(dataSource).locations(locations).load();
  }
}
