package io.github.brunocorreiadev.docgen.backend.reviews;

/** How much a finding matters. */
public enum FindingSeverity {
  /** To be solved before the change is used. */
  HIGH,
  /** Should be solved. */
  MEDIUM,
  /** A suggestion, or something worth knowing. */
  LOW
}
