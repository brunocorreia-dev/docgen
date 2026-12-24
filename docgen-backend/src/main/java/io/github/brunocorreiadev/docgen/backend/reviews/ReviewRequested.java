package io.github.brunocorreiadev.docgen.backend.reviews;

import java.util.UUID;

/** The user asked for a review of a task that is over. */
public record ReviewRequested(UUID taskId, UUID reviewId) {}
