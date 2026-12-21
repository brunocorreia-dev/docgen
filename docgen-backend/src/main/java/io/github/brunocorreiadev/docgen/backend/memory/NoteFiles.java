package io.github.brunocorreiadev.docgen.backend.memory;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * File names of the notes DocGen writes in the vault. The title is the name, as Obsidian users
 * expect ("Autenticação JWT.md"), minus what a file name or an Obsidian link cannot hold. The name
 * is chosen once, when the note first reaches the vault: renaming the file on a title change would
 * break the user's links to it.
 */
final class NoteFiles {

  /** The namespace DocGen writes into, at the root of the vault (target architecture §7.2). */
  static final String NAMESPACE = "DocGen";

  static final String EXTENSION = ".md";

  /** Longest name before the extension: long paths still fail on some Windows setups. */
  static final int MAX_NAME_LENGTH = 100;

  private NoteFiles() {}

  /**
   * The vault-relative path for a new note: {@code DocGen/<folder>/<title>.md}, with " (2)", " (3)"
   * and so on added when {@code taken} says the path is in use.
   */
  static String newPath(String folder, String title, Predicate<String> taken) {
    String base = name(title);
    String path = NAMESPACE + "/" + folder + "/" + base + EXTENSION;
    for (int n = 2; taken.test(path); n++) {
      path = NAMESPACE + "/" + folder + "/" + base + " (" + n + ")" + EXTENSION;
    }
    return path;
  }

  /**
   * The title as a file name: characters that Windows, macOS or Obsidian links refuse ({@code
   * <>:"/\|?*#^[]}) become spaces, blanks collapse, and no dot or space ends the name.
   */
  static String name(String title) {
    String name =
        NoteText.shown(title)
            .replaceAll("[<>:\"/\\\\|?*#^\\[\\]]", " ")
            .replaceAll("\\s+", " ")
            .strip();
    name = NoteText.truncate(name, MAX_NAME_LENGTH).replaceAll("[. ]+$", "");
    if (name.isEmpty() || name.startsWith(".")) {
      name = "Note " + name.replaceAll("^\\.+", "");
      name = name.strip();
    }
    // A title such as "CON" or "nul" is a device name on Windows.
    return AuthorizedWriter.isValidRelativePath(name + EXTENSION) ? name : name + " note";
  }

  /** The title of a note DocGen does not manage: its file name without the extension. */
  static String titleOf(String path) {
    String file = path.substring(path.lastIndexOf('/') + 1);
    String title =
        file.toLowerCase(Locale.ROOT).endsWith(EXTENSION)
            ? file.substring(0, file.length() - EXTENSION.length())
            : file;
    String shown = NoteText.shown(title);
    return shown.isEmpty() ? "Untitled" : shown;
  }
}
