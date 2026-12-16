package io.github.brunocorreiadev.docgen.backend.requirements;

import java.time.Instant;
import java.util.UUID;

public record RequirementInfo(
    UUID id,
    UUID projectId,
    String code,
    String title,
    String description,
    RequirementCategory category,
    RequirementPriority priority,
    RequirementStatus status,
    Instant createdAt,
    Instant updatedAt) {}
