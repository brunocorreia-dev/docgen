package io.github.brunocorreiadev.docgen.backend.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;

/**
 * Which migrations the open database has.
 *
 * @param version the last migration applied, such as {@code 9}; null in a database without any
 * @param pending migrations this DocGen brings and the database does not have yet
 * @param newer whether this DocGen does not know the last one: a newer release wrote the database
 */
public record SchemaStatus(String version, int pending, boolean newer) {

  /** Reads it from the database that {@code flyway} points at. */
  static SchemaStatus of(Flyway flyway) {
    MigrationInfoService migrations = flyway.info();
    MigrationInfo last = migrations.current();
    return last == null
        ? new SchemaStatus(null, migrations.pending().length, false)
        : new SchemaStatus(
            last.getVersion().getVersion(),
            migrations.pending().length,
            last.getState() == MigrationState.FUTURE_SUCCESS);
  }
}
