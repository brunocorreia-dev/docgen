package io.github.brunocorreiadev.docgen.backend.memory;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * The opaque cursor of the note list: the last note of a page (update instant, then id). Keyset
 * pagination, as for tasks, so a note written while the client pages does not shift the next page.
 */
final class NoteCursor {

  static final int MAX_LENGTH = 200;

  private static final String VERSION = "n1";

  record Position(Instant at, UUID id) {}

  private NoteCursor() {}

  static String encode(Instant at, UUID id) {
    String plain =
        String.join("|", VERSION, at.getEpochSecond() + "." + at.getNano(), id.toString());
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(plain.getBytes(StandardCharsets.US_ASCII));
  }

  static Position decode(String cursor) {
    if (cursor.length() > MAX_LENGTH) {
      throw invalid();
    }
    try {
      String plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
      String[] parts = plain.split("\\|", -1);
      if (parts.length != 3 || !parts[0].equals(VERSION)) {
        throw invalid();
      }
      String[] instant = parts[1].split("\\.", -1);
      if (instant.length != 2) {
        throw invalid();
      }
      Instant at = Instant.ofEpochSecond(Long.parseLong(instant[0]), Long.parseLong(instant[1]));
      UUID id = UUID.fromString(parts[2]);
      if (!id.toString().equals(parts[2])) {
        throw invalid();
      }
      return new Position(at, id);
    } catch (IllegalArgumentException | DateTimeException | ArithmeticException e) {
      throw invalid();
    }
  }

  private static MemoryException invalid() {
    return MemoryException.invalid("invalid cursor");
  }
}
