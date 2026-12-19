package io.github.brunocorreiadev.docgen.backend.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * An entry of the audit trail as the rest of the application sees it.
 *
 * @param projectId the project the action was about, if any; it may no longer exist
 * @param taskId the task the action was about, if any; it may no longer exist
 * @param detail identifiers, versions, paths and hashes; empty when there are none
 */
public record AuditEventInfo(
    UUID id,
    Instant occurredAt,
    Actor actor,
    String action,
    UUID projectId,
    UUID taskId,
    Map<String, Object> detail) {}
