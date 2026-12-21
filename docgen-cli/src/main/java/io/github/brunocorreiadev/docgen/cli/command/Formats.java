package io.github.brunocorreiadev.docgen.cli.command;

import java.util.Locale;
import java.util.UUID;

/** Text formats shared by commands. JSON output never uses these: it prints raw values. */
final class Formats {

  /** Length of the id shown in tables; {@link ProjectResolver} accepts it as a reference. */
  static final int SHORT_ID = 8;

  private Formats() {}

  static String shortId(UUID id) {
    return shortId(id.toString());
  }

  /** The start of an id as the API writes it (a UUID in its canonical, lower-case form). */
  static String shortId(String id) {
    return id.length() <= SHORT_ID ? id : id.substring(0, SHORT_ID);
  }

  /** Bytes in binary units, one decimal: {@code 512 B}, {@code 1.5 KiB}, {@code 3.2 MiB}. */
  static String bytes(long bytes) {
    if (bytes < 1024) {
      return bytes + " B";
    }
    String[] units = {"KiB", "MiB", "GiB", "TiB"};
    double value = bytes;
    int unit = -1;
    while (value >= 1024 && unit < units.length - 1) {
      value /= 1024;
      unit++;
    }
    return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
  }

  /** {@code 1 file}, {@code 2 files}. */
  static String count(long count, String noun) {
    return count(count, noun, noun + "s");
  }

  /** For nouns whose plural is not the singular plus "s", such as "dependency". */
  static String count(long count, String singular, String plural) {
    return count + " " + (count == 1 ? singular : plural);
  }
}
