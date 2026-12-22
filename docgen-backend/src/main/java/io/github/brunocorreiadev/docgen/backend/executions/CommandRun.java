package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import java.time.Duration;
import java.util.List;

/**
 * What a command operation runs, as declared when it was proposed, and how it ended.
 *
 * @param outcome null until it has run, and for a run DocGen did not see the end of
 * @param exitCode only when it exited by itself
 * @param output the end of what it printed, with secrets masked; null until it has run
 */
public record CommandRun(
    String name,
    List<String> line,
    Duration timeout,
    boolean preapproved,
    CommandResult.Outcome outcome,
    Integer exitCode,
    String output,
    boolean outputCut,
    Duration duration) {

  public CommandRun {
    line = List.copyOf(line);
  }

  /** Whether it ran to the end and said it went well. */
  public boolean succeeded() {
    return outcome == CommandResult.Outcome.EXITED && exitCode == 0;
  }
}
