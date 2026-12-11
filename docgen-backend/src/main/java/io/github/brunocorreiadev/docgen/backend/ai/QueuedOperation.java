package io.github.brunocorreiadev.docgen.backend.ai;

import java.util.UUID;

/**
 * An operation in a lane, for the visible queue (D-24).
 *
 * @param projectId null for operations outside any project
 * @param running whether it is the one being executed; the others wait in order
 */
public record QueuedOperation(
    UUID operationId, Lane lane, UUID projectId, String type, String model, boolean running) {}
