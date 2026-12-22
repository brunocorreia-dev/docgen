package io.github.brunocorreiadev.docgen.backend.files;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Published by {@link AuthorizedWriter} after a file is on disk, for the audit trail. The write has
 * already happened when this is published: listeners record it, they cannot undo it.
 *
 * @param kind whether the file went into a repository, to a folder the user chose or to the vault
 * @param projectId the project whose repository was written; null for an export
 * @param path the file as the user knows it: relative to the repository, or absolute for an export
 *     and a vault note
 * @param sha256 hash of the new content
 * @param bytes size of the new content
 */
public record FileWritten(Kind kind, UUID projectId, String path, String sha256, long bytes) {

  public enum Kind {
    REPOSITORY,
    EXPORT,
    /** A note of the memory, in the vault's {@code DocGen/} namespace. */
    VAULT
  }

  static FileWritten toRepository(UUID projectId, String relativePath, String sha256, long bytes) {
    return new FileWritten(
        Kind.REPOSITORY, projectId, relativePath.replace('\\', '/'), sha256, bytes);
  }

  static FileWritten toVault(Path file, String sha256, long bytes) {
    return new FileWritten(Kind.VAULT, null, file.toString(), sha256, bytes);
  }

  static FileWritten export(Path file, String sha256, long bytes) {
    return new FileWritten(Kind.EXPORT, null, file.toString(), sha256, bytes);
  }
}
