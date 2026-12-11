package io.github.brunocorreiadev.docgen.backend.documents;

import java.time.Instant;
import java.util.UUID;

/**
 * A document of a project.
 *
 * @param targetPath where it goes in the repository, relative to its root
 * @param latestVersion number of the newest version, 0 when it has none
 */
public record DocumentInfo(
    UUID id,
    UUID projectId,
    DocumentKind kind,
    String targetPath,
    Instant createdAt,
    Instant updatedAt,
    int latestVersion) {}
