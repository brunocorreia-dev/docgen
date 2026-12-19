package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;

/**
 * The opaque cursor of the project list: the sort value and id of the last project of a page.
 *
 * <p>Keyset pagination, like the task cursor: a project added or removed while a client pages does
 * not shift the next page. The cursor names the order it was made for and is refused under another
 * one. A name can hold any character, so it goes last in the encoded text and is read back whole.
 */
final class ProjectCursor {

  /**
   * Same bound as the contract's {@code cursor} parameter. A 100-character name can take 300 bytes
   * in UTF-8, so this cursor is longer than the task cursor.
   */
  static final int MAX_LENGTH = 1024;

  private static final String VERSION = "p1";

  /**
   * Where a project sits in the order: its name for {@link ProjectQuery.Sort#NAME}, otherwise the
   * instant of the sort column.
   */
  record Position(String name, Instant at, UUID id) {

    static Position of(ProjectQuery query, ProjectInfo project) {
      return switch (query.sort()) {
        case NAME -> new Position(project.name(), null, project.id());
        case CREATED_AT -> new Position(null, project.createdAt(), project.id());
        case UPDATED_AT -> new Position(null, project.updatedAt(), project.id());
      };
    }
  }

  private ProjectCursor() {}

  /** The order of the query; the id breaks ties, so no two projects compare equal. */
  static Comparator<Position> order(ProjectQuery query) {
    Comparator<Position> ascending =
        query.sort() == ProjectQuery.Sort.NAME
            ? Comparator.comparing((Position p) -> p.name().toLowerCase(Locale.ROOT))
                .thenComparing(Position::name)
                .thenComparing(Position::id)
            : Comparator.comparing(Position::at).thenComparing(Position::id);
    return query.descending() ? ascending.reversed() : ascending;
  }

  static String encode(ProjectQuery query, ProjectInfo last) {
    Position position = Position.of(query, last);
    String value =
        position.name() != null
            ? position.name()
            : position.at().getEpochSecond() + "." + position.at().getNano();
    String plain =
        String.join(
            "|", VERSION, order(query.sort(), query.descending()), last.id().toString(), value);
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(plain.getBytes(StandardCharsets.UTF_8));
  }

  static Position decode(ProjectQuery query, String cursor) {
    if (cursor.length() > MAX_LENGTH) {
      throw invalid();
    }
    try {
      String plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      // Four parts at most: a '|' inside the name stays in the last one.
      String[] parts = plain.split("\\|", 4);
      if (parts.length != 4
          || !parts[0].equals(VERSION)
          || !parts[1].equals(order(query.sort(), query.descending()))) {
        throw invalid();
      }
      UUID id = UUID.fromString(parts[2]);
      if (!id.toString().equals(parts[2])) {
        throw invalid();
      }
      if (query.sort() == ProjectQuery.Sort.NAME) {
        return new Position(parts[3], null, id);
      }
      String[] instant = parts[3].split("\\.", -1);
      if (instant.length != 2) {
        throw invalid();
      }
      return new Position(
          null, Instant.ofEpochSecond(Long.parseLong(instant[0]), Long.parseLong(instant[1])), id);
    } catch (IllegalArgumentException | DateTimeException | ArithmeticException e) {
      throw invalid();
    }
  }

  private static String order(ProjectQuery.Sort sort, boolean descending) {
    String column =
        switch (sort) {
          case NAME -> "n";
          case CREATED_AT -> "c";
          case UPDATED_AT -> "u";
        };
    return column + (descending ? "d" : "a");
  }

  private static WorkspaceException invalid() {
    return new WorkspaceException(Reason.INVALID_QUERY, "invalid cursor for this order");
  }
}
