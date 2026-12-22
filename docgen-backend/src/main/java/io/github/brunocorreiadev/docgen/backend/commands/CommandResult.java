package io.github.brunocorreiadev.docgen.backend.commands;

import java.time.Duration;

/**
 * How a command ended.
 *
 * @param exitCode only when it exited by itself
 * @param output the end of what it printed, with secrets masked
 * @param cut whether the start of the output was dropped
 */
public record CommandResult(
    Outcome outcome, Integer exitCode, String output, boolean cut, Duration duration) {

  public enum Outcome {
    EXITED,
    /** Took longer than its timeout and was stopped. */
    TIMED_OUT,
    /** Stopped because the task was cancelled or DocGen is closing. */
    STOPPED,
    /** The program does not exist or could not be started. */
    NOT_STARTED
  }

  /** Whether it ran to the end and said it went well. */
  public boolean succeeded() {
    return outcome == Outcome.EXITED && exitCode == 0;
  }
}
