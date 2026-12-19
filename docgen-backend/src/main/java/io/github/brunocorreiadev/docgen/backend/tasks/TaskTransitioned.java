package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import java.time.Instant;
import java.util.UUID;

/**
 * Published in the transaction of every transition, after the row is written. {@link
 * TaskEventRecorder} turns it into domain events in the same transaction (D-34).
 *
 * @param from null for the creation of the task
 */
public record TaskTransitioned(
    UUID taskId,
    UUID projectId,
    TaskState from,
    TaskState to,
    Actor actor,
    String reason,
    Instant at) {}
