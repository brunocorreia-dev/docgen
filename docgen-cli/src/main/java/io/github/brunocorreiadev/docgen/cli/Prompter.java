package io.github.brunocorreiadev.docgen.cli;

import java.io.Console;

/** Asks the person at the terminal a yes/no question. */
@FunctionalInterface
public interface Prompter {

  /** Shows the question and returns true only for an explicit yes. */
  boolean confirm(String question);

  /**
   * The system console, or null when the JVM has none: standard input or output is a pipe or a
   * file, as in scripts and CI. Commands then behave as with {@code --non-interactive}.
   */
  static Prompter system() {
    Console console = System.console();
    if (console == null) {
      return null;
    }
    return question -> {
      String answer = console.readLine("%s [y/N] ", question);
      if (answer == null) {
        return false;
      }
      String trimmed = answer.strip();
      return trimmed.equalsIgnoreCase("y") || trimmed.equalsIgnoreCase("yes");
    };
  }
}
