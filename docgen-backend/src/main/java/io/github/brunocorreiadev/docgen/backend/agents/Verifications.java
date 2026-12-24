package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the verifications of an execution say about the files as they are now (D-49).
 *
 * <p>A result is about the content it ran on and about no other. That is asked of the content, not
 * of the order of what DocGen did: the user edits files too, and so may a command.
 *
 * @param current the last run of each verification that ran on this very content, whatever its
 *     result
 * @param outdated the last run of each of the others: on another content, or on one nobody knows
 * @param notRun the names of those with no result, such as one the user refused
 */
record Verifications(
    List<OperationInfo> current, List<OperationInfo> outdated, List<String> notRun) {

  private static final String NONE_KNOWN =
      "no verification is known to have run on the files as they are";

  Verifications {
    current = List.copyOf(current);
    outdated = List.copyOf(outdated);
    notRun = List.copyOf(notRun);
  }

  /**
   * @param operations of one execution, oldest first
   * @param content the content of the project now; null when it cannot be told, and then no result
   *     is known to be about it
   */
  static Verifications of(List<OperationInfo> operations, String content) {
    List<OperationInfo> current = new ArrayList<>();
    List<OperationInfo> outdated = new ArrayList<>();
    List<String> notRun = new ArrayList<>();
    lastRuns(operations)
        .forEach((name, run) -> {
          if (run == null) {
            notRun.add(name);
          } else if (content != null && content.equals(run.command().contentSha256())) {
            current.add(run);
          } else {
            outdated.add(run);
          }
        });
    return new Verifications(current, outdated, notRun);
  }

  /**
   * The verifications that failed the last time they ran, on whatever content: what a correction
   * has to solve, not what is true of the files now.
   */
  static List<OperationInfo> lastFailures(List<OperationInfo> operations) {
    return lastRuns(operations).values().stream()
        .filter(run -> run != null && !run.command().succeeded())
        .toList();
  }

  /** By name, in the order they were first proposed; null for one without a result. */
  private static Map<String, OperationInfo> lastRuns(List<OperationInfo> operations) {
    Map<String, OperationInfo> byName = new LinkedHashMap<>();
    for (OperationInfo operation : operations) {
      if (operation.stepIndex() != null || operation.kind() != OperationKind.COMMAND) {
        continue;
      }
      String name = operation.command().name();
      if (ExecutionFlow.hasResult(operation.command())) {
        byName.put(name, operation);
      } else if (!byName.containsKey(name)) {
        byName.put(name, null);
      }
    }
    return byName;
  }

  static List<String> names(List<OperationInfo> runs) {
    return runs.stream().map(run -> run.command().name()).toList();
  }

  /** Those that say nothing about the files as they are, by name. */
  List<String> missing() {
    List<String> names = new ArrayList<>(names(outdated));
    names.addAll(notRun);
    return names;
  }

  /** For the history of the task: what is known, and what is not. */
  String summary() {
    if (current.isEmpty()) {
      return outdated.isEmpty() ? "no verification ran" : NONE_KNOWN;
    }
    String verified = "verified by " + String.join(", ", names(current));
    return missing().isEmpty() ? verified : verified + "; " + shortfall();
  }

  /** What is missing for the files to be verified; empty when nothing is. */
  String shortfall() {
    if (current.isEmpty()) {
      return outdated.isEmpty() ? "nothing was verified" : NONE_KNOWN;
    }
    return missing().isEmpty() ? "" : "not verified by " + String.join(", ", missing());
  }
}
