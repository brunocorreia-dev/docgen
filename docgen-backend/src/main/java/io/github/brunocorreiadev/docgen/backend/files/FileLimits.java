package io.github.brunocorreiadev.docgen.backend.files;

/**
 * Limits of the file guardian (EP05-T01, EP05-T05).
 *
 * @param maxEntries files and directories the inventory visits before it stops
 * @param maxDepth directory levels below the project root
 * @param maxFileBytes largest file read into a context package
 * @param maxPackageCost largest context package, measured as the length of its file paths and
 *     contents once written as JSON; keeps requests below the engine's 1 MiB limit
 * @param maxPackageFiles most files in one context package
 */
public record FileLimits(
    int maxEntries, int maxDepth, int maxFileBytes, int maxPackageCost, int maxPackageFiles) {

  /** Defaults, documented in the backend README. */
  public static final FileLimits DEFAULT = new FileLimits(50_000, 32, 256 * 1024, 700_000, 2_000);

  public FileLimits {
    if (maxEntries < 1
        || maxDepth < 1
        || maxFileBytes < 1
        || maxPackageCost < 1
        || maxPackageFiles < 1) {
      throw new IllegalArgumentException("File limits must be positive");
    }
    if (maxPackageCost > 900_000) {
      throw new IllegalArgumentException("A context package must stay below the 1 MiB request");
    }
  }
}
