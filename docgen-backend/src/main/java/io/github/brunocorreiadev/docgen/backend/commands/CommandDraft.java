package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.List;

/**
 * A command the user wants to declare.
 *
 * @param name what the model and the user call it, such as {@code test}
 * @param line the program and its arguments, one by one; DocGen adds no shell to split or expand it
 * @param timeoutSeconds after which it is stopped with everything it started
 * @param verification whether it runs after the last step of an execution
 * @param preapproved whether it runs without asking each time
 */
public record CommandDraft(
    String name, List<String> line, int timeoutSeconds, boolean verification, boolean preapproved) {

  public static final int DEFAULT_TIMEOUT_SECONDS = 600;

  public CommandDraft {
    line = List.copyOf(line);
  }
}
