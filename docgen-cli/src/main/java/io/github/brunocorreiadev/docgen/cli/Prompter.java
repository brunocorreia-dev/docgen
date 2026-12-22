package io.github.brunocorreiadev.docgen.cli;

import java.io.Console;

/** Asks the person at the terminal. */
@FunctionalInterface
public interface Prompter {

  /** Shows the question and returns true only for an explicit yes. */
  boolean confirm(String question);

  /** Shows the question and returns one line, or an empty text when there is no answer. */
  default String read(String question) {
    return "";
  }

  /**
   * The system console, or null when the JVM has none: standard input or output is a pipe or a
   * file, as in scripts and CI. Commands then behave as with {@code --non-interactive}.
   */
  static Prompter system() {
    Console console = System.console();
    if (console == null) {
      return null;
    }
    return new Prompter() {
      @Override
      public boolean confirm(String question) {
        String answer = read(question + " [y/N]");
        return answer.equalsIgnoreCase("y") || answer.equalsIgnoreCase("yes");
      }

      @Override
      public String read(String question) {
        String answer = console.readLine("%s ", question);
        return answer == null ? "" : answer.strip();
      }
    };
  }
}
