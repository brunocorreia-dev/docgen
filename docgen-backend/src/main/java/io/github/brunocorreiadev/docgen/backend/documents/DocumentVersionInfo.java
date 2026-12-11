package io.github.brunocorreiadev.docgen.backend.documents;

import java.time.Instant;
import java.util.UUID;

/**
 * A version of a document, without its content.
 *
 * @param operationId model, promptVersion set for generated versions
 * @param appliedAt when this version was written into the repository, if it was
 */
public record DocumentVersionInfo(
    UUID id,
    UUID documentId,
    int number,
    VersionSource source,
    String sha256,
    int length,
    UUID operationId,
    String model,
    String promptVersion,
    Instant createdAt,
    Instant appliedAt) {}
