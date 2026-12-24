package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ReviewView;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSource;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewVerdict;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;

/** Text of a review, for {@code docgen review} and for the end of an execution. */
final class ReviewFormats {

  private ReviewFormats() {}

  /** The verdict, what the model wrote, and every finding, the most serious first. */
  static void print(Output output, ReviewView review) {
    boolean approved = ReviewVerdict.APPROVED.name().equals(review.verdict());
    output.line(
        Style.BOLD,
        "Review "
            + review.number()
            + " of task "
            + Formats.shortId(review.taskId())
            + ", by "
            + review.model());
    if (review.verdict() != null) {
      output.line(
          approved ? Style.GREEN : Style.YELLOW,
          approved
              ? "Nothing serious was found. That is not a proof: a model misses things."
              : "It asks for changes.");
    }
    if (review.summary() != null && !review.summary().isBlank()) {
      output.block(TaskFormats.indent(review.summary()));
    }
    for (ReviewView.FindingView finding : review.findings()) {
      output.line();
      output.line(
          finding.severity()
              + " "
              + finding.category()
              + (finding.path() == null ? "" : " " + finding.path())
              + (finding.source().equals(FindingSource.DOCGEN.name())
                  ? " (a rule of DocGen)"
                  : ""));
      output.block(TaskFormats.indent(finding.message()));
      if (finding.suggestion() != null) {
        output.block(TaskFormats.indent("Suggestion: " + finding.suggestion()));
      }
    }
  }
}
