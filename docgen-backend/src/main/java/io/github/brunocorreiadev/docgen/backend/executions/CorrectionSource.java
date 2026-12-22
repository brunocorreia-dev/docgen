package io.github.brunocorreiadev.docgen.backend.executions;

/** What asked for a correction. */
public enum CorrectionSource {
  /** One of the project's verifications failed. */
  VERIFICATION,
  /** The review found something that has to be solved. */
  REVIEW
}
