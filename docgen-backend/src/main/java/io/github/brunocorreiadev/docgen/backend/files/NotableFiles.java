package io.github.brunocorreiadev.docgen.backend.files;

import java.util.Locale;
import java.util.Set;

/**
 * Files whose change deserves a second look, told by their path alone: they change how the project
 * is built, what CI runs or the shape of a database. Used to warn the user, never to refuse.
 */
public final class NotableFiles {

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

  private NotableFiles() {}

  /** Whether the file decides how the project is built or what it depends on. */
  public static boolean isBuild(String path) {
    return BUILD_FILES.contains(name(path));
  }

  /** Whether the file defines a CI pipeline. */
  public static boolean isPipeline(String path) {
    String file = path.toLowerCase(Locale.ROOT);
    return file.startsWith(".github/workflows/")
        || file.startsWith(".circleci/")
        || file.equals(".gitlab-ci.yml")
        || file.equals("azure-pipelines.yml")
        || file.equals("jenkinsfile");
  }

  /** Flyway, Alembic, Django, Rails and Prisma: a folder with a telling name, or V1__name.sql. */
  public static boolean isMigration(String path) {
    String file = "/" + path.toLowerCase(Locale.ROOT);
    if (file.contains("/migration/")
        || file.contains("/migrations/")
        || file.contains("/migrate/")
        || file.contains("/alembic/versions/")) {
      return true;
    }
    String name = name(path);
    return name.length() > 1
        && name.charAt(0) == 'v'
        && Character.isDigit(name.charAt(1))
        && name.contains("__")
        && name.endsWith(".sql");
  }

  private static String name(String path) {
    return path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
  }
}
