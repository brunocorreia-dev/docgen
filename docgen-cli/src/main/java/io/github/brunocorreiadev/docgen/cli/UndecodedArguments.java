package io.github.brunocorreiadev.docgen.cli;

import java.util.List;

/**
 * Arguments the JVM could not decode. It reads them in the charset of the locale and puts U+FFFD in
 * place of what does not fit, without an error: with no locale on Linux (a container, a cron job),
 * {@code --title "Decisão"} arrives as "Decis\uFFFD\uFFFDo". Storing that would damage the user's
 * text and tell nobody, so the command is refused instead.
 *
 * <p>A text that really has U+FFFD in it can still be given in a file ({@code --body-file}).
 */
final class UndecodedArguments {

  static final String MESSAGE =
      "An argument has characters that this terminal's locale cannot pass on.";

  static final String HINT =
      "Run the command again with a UTF-8 locale, for example with LC_ALL=C.UTF-8 set.";

  private UndecodedArguments() {}

  static boolean in(List<String> args) {
    return args.stream().anyMatch(arg -> arg.indexOf('\uFFFD') >= 0);
  }
}
