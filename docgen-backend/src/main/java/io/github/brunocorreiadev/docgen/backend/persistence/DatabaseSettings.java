package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.nio.file.Path;
import java.util.Map;

/**
 * Connection settings of the embedded H2 database, derived from the data directory (ADR 0003).
 *
 * <p>The database runs inside the application JVM in file mode: no server, no TCP port, and only
 * the Java application can open it (the Python engine never gets its location).
 */
public final class DatabaseSettings {

  /** Base name of the database files ({@code docgen.mv.db}). */
  public static final String DATABASE_NAME = "docgen";

  private DatabaseSettings() {}

  /** JDBC URL of the database inside {@code dataDirectory}. */
  public static String jdbcUrl(DataDirectory dataDirectory) {
    Path base = dataDirectory.databaseDirectory().resolve(DATABASE_NAME).toAbsolutePath();
    String location = base.toString().replace('\\', '/');
    // ';' separates settings in an H2 URL: a path containing it would inject settings.
    if (location.contains(";")) {
      throw new IllegalStateException(
          "The data directory path must not contain ';': " + dataDirectory);
    }
    // DB_CLOSE_ON_EXIT=FALSE: Spring closes the pool, and with it the database, on shutdown;
    // H2's own shutdown hook would race with it.
    return "jdbc:h2:file:" + location + ";DB_CLOSE_ON_EXIT=FALSE";
  }

  /** Spring properties that point the data source, Flyway and JPA at that database. */
  public static Map<String, Object> springProperties(DataDirectory dataDirectory) {
    return Map.of(
        "spring.datasource.url", jdbcUrl(dataDirectory),
        "spring.datasource.username", "sa",
        "spring.datasource.password", "");
  }
}
