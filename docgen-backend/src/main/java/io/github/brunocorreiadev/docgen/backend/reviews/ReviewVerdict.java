package io.github.brunocorreiadev.docgen.backend.reviews;

import java.util.List;

/** What the findings of a review add up to. */
public enum ReviewVerdict {
  APPROVED,
  CHANGES_REQUESTED;

  /**
   * Computed here and never asked of the model, whose verdict could contradict its own findings
   * (D-49). What DocGen finds by rule informs and does not ask for a change.
   */
  static ReviewVerdict of(List<Finding> findings) {
    return findings.stream().anyMatch(Finding::mustBeSolved) ? CHANGES_REQUESTED : APPROVED;
  }
}
