package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.files.SensitiveFiles;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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

  private static final Set<String> BUILD_FILES =
      Set.of(
          "pom.xml",
          "build.gradle",
          "build.gradle.kts",
          "settings.gradle",
          "settings.gradle.kts",
          "package.json",
          "package-lock.json",
          "pnpm-lock.yaml",
          "yarn.lock",
          "pyproject.toml",
          "requirements.txt",
          "uv.lock",
          "poetry.lock",
          "go.mod",
          "cargo.toml",
          "dockerfile",
          "makefile");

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
        file -> BUILD_FILES.contains(name(file)),
        "Changes how the project is built or what it depends on: ");
    add(
        risks,
        files,
        PlanRisks::pipeline,
        "Changes the CI pipeline, which runs with the repository's permissions: ");
    add(
        risks,
        files,
        PlanRisks::migration,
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

  private static boolean pipeline(String file) {
    String path = file.toLowerCase(Locale.ROOT);
    return path.startsWith(".github/workflows/")
        || path.startsWith(".circleci/")
        || path.equals(".gitlab-ci.yml")
        || path.equals("azure-pipelines.yml")
        || path.equals("jenkinsfile");
  }

  /** Flyway, Alembic, Django, Rails and Prisma: a folder with a telling name, or V1__name.sql. */
  private static boolean migration(String file) {
    String path = "/" + file.toLowerCase(Locale.ROOT);
    if (path.contains("/migration/")
        || path.contains("/migrations/")
        || path.contains("/migrate/")
        || path.contains("/alembic/versions/")) {
      return true;
    }
    String name = name(file);
    return name.length() > 1
        && name.charAt(0) == 'v'
        && Character.isDigit(name.charAt(1))
        && name.contains("__")
        && name.endsWith(".sql");
  }

  private static String name(String file) {
    return file.substring(file.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
  }
}
