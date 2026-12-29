package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import org.flywaydb.core.Flyway;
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
    return SchemaStatus.of(flyway);
  }
}
