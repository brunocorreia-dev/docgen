package io.github.brunocorreiadev.docgen.cli.doctor;

/**
 * What the diagnosis found about one part of the environment.
 *
 * @param id stable name for scripts, such as {@code database}
 * @param label the name people read
 * @param detail what was found, in one sentence
 * @param action what the user can do about it, or null when nothing is needed
 */
public record Check(
    String id, Group group, String label, State state, String detail, String action) {

  /** The part of the report a check belongs to, in the order of the report. */
  public enum Group {
    APPLICATION,
    CORE,
    AI,
    MACHINE
  }

  public enum State {
    OK,
    /** DocGen works, but a part of it does not. */
    WARNING,
    /** DocGen cannot work until this is fixed. */
    ERROR,
    /** Could not be found out, or was not looked at. Never a guess. */
    UNKNOWN
  }
}
