package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * The opaque cursor of the task list: the position of the last task of a page in the order of the
 * query (instant of the sort column, then id). Keyset pagination, so a task created while the
 * client pages does not shift the next page. The cursor names the order it was made for; using it
 * with another order is refused instead of returning a wrong page.
 */
final class TaskCursor {

  /**
   * A task cursor is under 100 characters, so anything longer is not one of ours. The contract
   * allows 1024 because a project cursor carries the last project's name.
   */
  static final int MAX_LENGTH = 200;

  private static final String VERSION = "t1";

  record Position(Instant at, UUID id) {}

  private TaskCursor() {}

  static String encode(TaskQuery query, Instant at, UUID id) {
    String plain =
        String.join(
            "|", VERSION, order(query), at.getEpochSecond() + "." + at.getNano(), id.toString());
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(plain.getBytes(StandardCharsets.US_ASCII));
  }

  static Position decode(TaskQuery query, String cursor) {
    if (cursor.length() > MAX_LENGTH) {
      throw invalid();
    }
    try {
      String plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
      String[] parts = plain.split("\\|", -1);
      if (parts.length != 4 || !parts[0].equals(VERSION) || !parts[1].equals(order(query))) {
        throw invalid();
      }
      String[] instant = parts[2].split("\\.", -1);
      if (instant.length != 2) {
        throw invalid();
      }
      Instant at = Instant.ofEpochSecond(Long.parseLong(instant[0]), Long.parseLong(instant[1]));
      UUID id = UUID.fromString(parts[3]);
      if (!id.toString().equals(parts[3])) {
        throw invalid();
      }
      return new Position(at, id);
    } catch (IllegalArgumentException | DateTimeException | ArithmeticException e) {
      throw invalid();
    }
  }

  private static String order(TaskQuery query) {
    return (query.sort() == TaskQuery.Sort.CREATED_AT ? "c" : "u")
        + (query.descending() ? "d" : "a");
  }

  private static TaskException invalid() {
    return new TaskException(Reason.INVALID_INPUT, "invalid cursor for this order");
  }
}
