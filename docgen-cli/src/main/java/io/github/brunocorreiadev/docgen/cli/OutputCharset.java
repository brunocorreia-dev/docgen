package io.github.brunocorreiadev.docgen.cli;

import com.sun.jna.platform.win32.Kernel32;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The charset of the text that the commands write.
 *
 * <p>On Windows, PowerShell reads what a program writes in the output code page of the console.
 * Java only uses a code page of the console while the stream is the console itself. For a pipe or a
 * file it takes the one of the system, which is another (1252 and not 850, in Portuguese), and
 * every accent of {@code docgen memory show <note> | Set-Clipboard} would arrive as some other
 * character.
 */
final class OutputCharset {

  private static final int UTF_8 = 65001;

  private OutputCharset() {}

  /** The one of the console on Windows; the one of Java where there is none, and elsewhere. */
  static Charset of(PrintStream stream) {
    if (OperatingSystem.current() != OperatingSystem.WINDOWS) {
      return stream.charset();
    }
    try {
      return ofCodePage(Kernel32.INSTANCE.GetConsoleOutputCP()).orElseGet(stream::charset);
    } catch (RuntimeException | LinkageError e) {
      // Windows could not be asked: the charset of Java is still right on the screen.
      return stream.charset();
    }
  }

  /**
   * Empty for 0, which is what a process without a console gets, and for one Java does not have.
   */
  static Optional<Charset> ofCodePage(int codePage) {
    if (codePage == UTF_8) {
      return Optional.of(StandardCharsets.UTF_8);
    }
    // Java calls the code pages of Chinese, Japanese, Korean and Thai "ms", and the others "cp".
    return Stream.of("ms" + codePage, "cp" + codePage)
        .filter(Charset::isSupported)
        .findFirst()
        .map(Charset::forName);
  }
}
