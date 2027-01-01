package io.github.brunocorreiadev.docgen.cli.doctor;

import io.github.brunocorreiadev.docgen.backend.logging.SensitiveDataMasker;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The last look at a text before it goes into a file the user may send to someone.
 *
 * <p>The diagnosis already writes two versions of what it finds, one for the screen and one without
 * names of files, folders or people. This catches what slipped through: a text that still has a
 * path of this machine is left out whole, because where a path ends inside a sentence cannot be
 * told for sure.
 */
final class Shareable {

  static final String LEFT_OUT = "(left out: it named a file or a folder of this machine)";
  static final String USER = "<user>";

  /** A drive, a network share, or a folder at the root of a Unix system. */
  private static final Pattern ABSOLUTE_PATH =
      Pattern.compile("\\b[A-Za-z]:[\\\\/]|\\\\\\\\[^\\\\\\s]|(?<![\\w.:/~-])~?/[^\\s/]+/");

  /** Account names that say nothing about a person, and that ordinary texts contain. */
  private static final Set<String> NOT_PERSONAL =
      Set.of("root", "user", "admin", "administrator", "docgen", "ollama", "system", "local");

  private final List<String> places;
  private final Pattern user;

  /**
   * @param places folders whose name alone may say something about the user
   * @param user name of the user's account, or null
   */
  Shareable(List<Path> places, String user) {
    this.places = places.stream().map(Path::toString).filter(place -> place.length() > 1).toList();
    this.user =
        user == null || user.isBlank() || NOT_PERSONAL.contains(user.toLowerCase(Locale.ROOT))
            ? null
            : Pattern.compile("(?iu)(?<!\\w)" + Pattern.quote(user) + "(?!\\w)");
  }

  String of(String text) {
    if (text == null) {
      return null;
    }
    if (places.stream().anyMatch(text::contains) || ABSOLUTE_PATH.matcher(text).find()) {
      return LEFT_OUT;
    }
    String masked = SensitiveDataMasker.mask(text);
    return user == null ? masked : user.matcher(masked).replaceAll(USER);
  }
}
