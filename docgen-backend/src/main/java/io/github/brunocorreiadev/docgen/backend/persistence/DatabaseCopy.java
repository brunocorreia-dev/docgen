package io.github.brunocorreiadev.docgen.backend.persistence;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;

/**
 * A copy of the database in a file, as it can be told without opening it.
 *
 * @param bytes size of the file
 * @param schemaVersion last migration of the database when it was copied
 * @param description what a copy that the user asked for says about itself; null in one taken
 *     before a migration, which only has the database
 */
public record DatabaseCopy(
    Path file,
    Kind kind,
    Instant createdAt,
    long bytes,
    String schemaVersion,
    Description description) {

  public DatabaseCopy {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  /** Why the copy was made. */
  public enum Kind {
    /** The user asked for it. DocGen never deletes it. */
    REQUESTED,
    /** Taken by DocGen before it changed the database; only the last few are kept. */
    BEFORE_MIGRATION
  }

  /**
   * The part of a copy that is not encrypted. It has numbers only: no name, path or text of the
   * user.
   *
   * @param format changes when a DocGen that reads this one could not read the next
   * @param application version of the DocGen that made the copy
   */
  public record Description(
      int format,
      Instant createdAt,
      String application,
      String schemaVersion,
      long projects,
      long tasks,
      long notes,
      long databaseBytes,
      String databaseSha256) {}

  /**
   * What the database of a copy has, once it was opened and read whole.
   *
   * @param newer whether a newer DocGen wrote it, which this one cannot work with
   * @param writableProjects in how many repositories DocGen was allowed to write
   * @param rows in every table together
   */
  public record Contents(
      String schemaVersion,
      boolean newer,
      long projects,
      long writableProjects,
      long tasks,
      long notes,
      long rows) {}
}
