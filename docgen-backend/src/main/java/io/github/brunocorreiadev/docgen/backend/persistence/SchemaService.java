package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;
import org.springframework.stereotype.Service;

/** Says which version of the schema the open database has. It only reads. */
@Service
public class SchemaService {

  private final Flyway flyway;

  SchemaService(Flyway flyway) {
    this.flyway = flyway;
  }

  public SchemaStatus status() {
    ThreadGuard.requireNotUiThread("read the schema version");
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
