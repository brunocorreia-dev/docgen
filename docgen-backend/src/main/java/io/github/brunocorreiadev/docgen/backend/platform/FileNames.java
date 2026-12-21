package io.github.brunocorreiadev.docgen.backend.platform;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** What this process can call a file. */
public final class FileNames {

  private static final boolean UNICODE = probe();

  private FileNames() {}

  /**
   * Whether names with accents, symbols or any other script reach the file system intact.
   *
   * <p>Windows and macOS always say yes. On Linux the JVM encodes names with the locale it started
   * in, and a container, a cron job or a service often starts without one: "Decisão.md" then reads
   * as "Decis\uFFFD\uFFFDo.md", a name that cannot be opened. The JVM settles this once, at
   * startup, so nothing inside the process can fix it.
   */
  public static boolean unicode() {
    return UNICODE;
  }

  /** A character outside every single-byte charset, so a Latin-1 locale fails too. */
  private static boolean probe() {
    try {
      Path.of("\u6587");
      return true;
    } catch (InvalidPathException e) {
      return false;
    }
  }
}
