package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import java.util.List;

/** A review as a model wrote it, without a verdict: that one is computed from the findings. */
record ReviewDraft(String summary, List<Finding> findings) {

  ReviewDraft {
    findings = List.copyOf(findings);
  }
}
