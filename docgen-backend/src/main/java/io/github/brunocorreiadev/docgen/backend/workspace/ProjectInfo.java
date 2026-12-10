package io.github.brunocorreiadev.docgen.backend.workspace;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/**
 * A project as the rest of the application sees it (immutable; the entity stays in this package).
 *
 * @param repositoryPath real path of the repository, as validated when the project was created
 * @param repositoryWriteAllowed whether DocGen may write into the repository (off by default)
 */
public record ProjectInfo(
    UUID id,
    String name,
    Path repositoryPath,
    boolean repositoryWriteAllowed,
    Instant createdAt,
    Instant updatedAt) {}
