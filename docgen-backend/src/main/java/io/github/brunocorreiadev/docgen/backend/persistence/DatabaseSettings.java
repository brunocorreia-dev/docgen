package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Connection settings of the embedded H2 database, derived from the data directory (ADR 0003).
 *
 * <p>The database runs inside the application JVM in file mode: no server, no TCP port, and only
 * the Java application can open it (the Python engine never gets its location). The file is
 * encrypted with the key from {@link DatabaseKeyStore} (ADR 0008).
 */
public final class DatabaseSettings {

  /** Base name of the database files ({@code docgen.mv.db}). */
  public static final String DATABASE_NAME = "docgen";

  static final String USER = "sa";

  private DatabaseSettings() {}

  /** JDBC URL of the encrypted database inside {@code dataDirectory}. */
  public static String jdbcUrl(DataDirectory dataDirectory) {
    // CIPHER=AES: the whole file is encrypted. TRACE_LEVEL_FILE=0: no trace file, which could
    // hold SQL text in the clear. DB_CLOSE_ON_EXIT=FALSE: Spring closes the pool, and with it the
    // database, on shutdown; H2 own shutdown hook would race with it.
    return baseUrl(dataDirectory) + ";CIPHER=AES;DB_CLOSE_ON_EXIT=FALSE;TRACE_LEVEL_FILE=0";
  }

  /** URL of a database from a release without encryption; for upgrade tests only. */
  static String unencryptedJdbcUrl(DataDirectory dataDirectory) {
    return baseUrl(dataDirectory) + ";DB_CLOSE_ON_EXIT=FALSE";
  }

  /**
   * H2 takes the file key and the user's password in one value, separated by a space; the user
   * password is empty, the key is what protects the data.
   */
  static String password(String key) {
    return Objects.requireNonNull(key, "key") + " ";
  }

  static Path databaseFile(DataDirectory dataDirectory) {
    return dataDirectory.databaseDirectory().resolve(DATABASE_NAME + ".mv.db");
  }

  /** Spring properties that point the data source, Flyway and JPA at that database. */
  public static Map<String, Object> springProperties(DataDirectory dataDirectory, String key) {
    return Map.of(
        "spring.datasource.url", jdbcUrl(dataDirectory),
        "spring.datasource.username", USER,
        "spring.datasource.password", password(key));
  }

  /**
   * JDBC URL of a copy of the database in {@code folder}, to look at and not to change. Rows are
   * read one at a time: a copy may be larger than the memory.
   */
  static String copyUrl(Path folder) {
    return baseUrl(folder)
        + ";CIPHER=AES;IFEXISTS=TRUE;ACCESS_MODE_DATA=r;LAZY_QUERY_EXECUTION=1;TRACE_LEVEL_FILE=0";
  }

  private static String baseUrl(DataDirectory dataDirectory) {
    return baseUrl(dataDirectory.databaseDirectory());
  }

  private static String baseUrl(Path folder) {
    Path base = folder.resolve(DATABASE_NAME).toAbsolutePath();
    String location = base.toString().replace('\\', '/');
    // ';' separates settings in an H2 URL: a path containing it would inject settings.
    if (location.contains(";")) {
      throw new IllegalStateException("The path of the database must not contain ';': " + folder);
    }
    return "jdbc:h2:file:" + location;
  }
}
