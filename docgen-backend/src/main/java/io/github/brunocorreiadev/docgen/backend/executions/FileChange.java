package io.github.brunocorreiadev.docgen.backend.executions;

/**
 * A checked change of one file, with its whole text before and after.
 *
 * @param path relative to the repository, with '/'
 * @param before null for a new file
 * @param beforeSha256 hash of the bytes on disk when the change was prepared; null for a new file
 * @param after null for a deletion
 */
public record FileChange(
    ChangeAction action,
    String path,
    String before,
    String beforeSha256,
    String after,
    String afterSha256) {}
