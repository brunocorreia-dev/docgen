package io.github.brunocorreiadev.docgen.cli.doctor;

/**
 * Something the user does with DocGen, and whether it can be done in this environment now.
 *
 * @param reason why not, or what to know before using it; null when there is nothing to say
 */
public record Capability(String id, String label, Availability state, String reason) {

  public enum Availability {
    AVAILABLE,
    UNAVAILABLE,
    /** What it needs was not checked. */
    UNKNOWN
  }
}
