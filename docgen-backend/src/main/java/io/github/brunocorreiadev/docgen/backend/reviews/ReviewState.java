package io.github.brunocorreiadev.docgen.backend.reviews;

/** Where a review is. */
public enum ReviewState {
  /** Wanted, and waiting for its turn or being written. */
  RUNNING,
  DONE,
  /** The model did not get there. What DocGen found by its own rules is kept. */
  FAILED
}
