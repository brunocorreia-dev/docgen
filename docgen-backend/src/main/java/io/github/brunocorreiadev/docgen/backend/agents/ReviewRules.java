package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changed;
import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.knowledge.FileKinds;
import io.github.brunocorreiadev.docgen.backend.reviews.Finding;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingCategory;
import io.github.brunocorreiadev.docgen.backend.reviews.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What DocGen notices about a result without a model (D-49). These findings inform and never ask
 * for changes: each has honest exceptions, such as a plan that names a file only to be read.
 */
final class ReviewRules {

  private static final int MAX_NAMED = 8;

  private ReviewRules() {}

  /**
   * @param verified whether a verification passed on the files as they are now
   */
  static List<Finding> of(PlanInfo plan, Changes changes, boolean verified) {
    List<Finding> findings = new ArrayList<>();
    if (!verified) {
      findings.add(
          Finding.rule(
              FindingCategory.TESTS,
              FindingSeverity.MEDIUM,
              null,
              "[DocGen] No verification ran on this result."));
    }
    List<String> changed = new ArrayList<>(changes.unreadable());
    changes.files().stream().map(Changed::path).forEach(changed::add);
    if (changed.stream().noneMatch(FileKinds::isTest)) {
      List<String> code = changed.stream().filter(FileKinds::isCode).toList();
      if (!code.isEmpty()) {
        findings.add(
            Finding.rule(
                FindingCategory.TESTS,
                FindingSeverity.LOW,
                null,
                "[DocGen] Code changed and no test did: " + named(code)));
      }
    }
    Set<String> touched = new HashSet<>(changed);
    List<String> untouched =
        plan.steps().stream()
            .flatMap(step -> step.files().stream())
            .map(ToolText::path)
            .distinct()
            .filter(path -> !touched.contains(path))
            .toList();
    if (!untouched.isEmpty()) {
      findings.add(
          Finding.rule(
              FindingCategory.QUALITY,
              FindingSeverity.LOW,
              null,
              "[DocGen] The plan names files that are as they were: " + named(untouched)));
    }
    return findings;
  }

  /** The review did not see everything, and must not look as if it did. */
  static Finding notShown(List<String> paths) {
    return Finding.rule(
        FindingCategory.QUALITY,
        FindingSeverity.MEDIUM,
        null,
        "[DocGen] The reviewer did not see all the changes of these files, which did not fit or"
            + " could not be read: "
            + named(paths));
  }

  private static String named(List<String> paths) {
    String names = paths.stream().limit(MAX_NAMED).collect(Collectors.joining(", "));
    int more = paths.size() - MAX_NAMED;
    return more > 0 ? names + " and " + more + " more" : names;
  }
}
