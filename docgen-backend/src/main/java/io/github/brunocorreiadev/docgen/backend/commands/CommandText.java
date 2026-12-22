package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.List;
import java.util.stream.Collectors;

/** How a command line is shown: one line in which every argument can be told apart. */
public final class CommandText {

  private CommandText() {}

  /** The arguments separated by spaces; one that has a space or a quote in it is quoted. */
  public static String of(List<String> line) {
    return line.stream().map(CommandText::argument).collect(Collectors.joining(" "));
  }

  private static String argument(String argument) {
    boolean plain =
        !argument.isEmpty()
            && argument.chars().noneMatch(c -> Character.isWhitespace(c) || c == '"' || c == '\'');
    return plain ? argument : "\"" + argument.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }
}
