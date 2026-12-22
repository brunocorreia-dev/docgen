package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.files.NotableFiles;
import io.github.brunocorreiadev.docgen.backend.files.SensitiveFiles;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The risks of a plan that need no model to see. They come before the model's own and are marked,
 * because a model misled by a file it read can leave its risks out (D-47).
 */
final class PlanRisks {

  static final String MARK = "[DocGen] ";

  private static final int MANY_STEPS = 12;
  private static final int MANY_FILES = 25;
  private static final int MAX_NAMED = 8;

  private PlanRisks() {}

  static List<String> of(PlanDraft plan, Inventory inventory) {
    Set<String> files = new LinkedHashSet<>();
    plan.steps().forEach(step -> step.files().forEach(file -> files.add(file.replace('\\', '/'))));
    Set<String> readable =
        inventory.files().stream().map(InventoryEntry::path).collect(Collectors.toSet());
    List<String> risks = new ArrayList<>();
    add(
        risks,
        files,
        SensitiveFiles::isSensitive,
        "Names files that usually hold credentials. DocGen does not read or change them: ");
    Predicate<String> ignored =
        file -> !SensitiveFiles.isSensitive(file) && excluded(file, inventory);
    add(risks, files, ignored, "Names files the project ignores or DocGen may not read: ");
    add(
        risks,
        files,
        NotableFiles::isBuild,
        "Changes how the project is built or what it depends on: ");
    add(
        risks,
        files,
        NotableFiles::isPipeline,
        "Changes the CI pipeline, which runs with the repository's permissions: ");
    add(
        risks,
        files,
        NotableFiles::isMigration,
        "Changes a database migration. One that already ran must not be edited: ");
    if (!inventory.truncated()) {
      add(
          risks,
          files,
          file ->
              !readable.contains(file)
                  && !SensitiveFiles.isSensitive(file)
                  && !excluded(file, inventory),
          "Names files that do not exist. Check that the plan means to create them: ");
    }
    if (plan.steps().size() > MANY_STEPS || files.size() > MANY_FILES) {
      risks.add(
          MARK
              + "Large plan: "
              + plan.steps().size()
              + " steps and "
              + files.size()
              + " files. Smaller tasks are easier to review.");
    }
    return risks;
  }

  private static void add(
      List<String> risks, Set<String> files, Predicate<String> applies, String text) {
    List<String> named = files.stream().filter(applies).toList();
    if (named.isEmpty()) {
      return;
    }
    String list = named.stream().limit(MAX_NAMED).collect(Collectors.joining(", "));
    String more = named.size() > MAX_NAMED ? " and " + (named.size() - MAX_NAMED) + " more" : "";
    risks.add(MARK + text + list + more);
  }

  private static boolean excluded(String file, Inventory inventory) {
    for (ExcludedEntry entry : inventory.excluded()) {
      if (entry.path().equals(file)
          || (entry.path().endsWith("/") && file.startsWith(entry.path()))) {
        return true;
      }
    }
    return false;
  }
}
