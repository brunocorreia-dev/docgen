package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import java.time.Instant;
import java.util.UUID;

/**
 * Published in the transaction of every transition, after the row is written. In B4 a transactional
 * listener turns it into a {@code domain_event} and an SSE event (D-34); until then nobody listens.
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
