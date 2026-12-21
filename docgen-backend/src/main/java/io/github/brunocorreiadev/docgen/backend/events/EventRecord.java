package io.github.brunocorreiadev.docgen.backend.events;

import java.time.Instant;
import java.util.UUID;

/**
 * One stored event, as the API streams it.
 *
 * @param id the position in the log: ids grow in commit order, with gaps where a transaction rolled
 *     back
 * @param type the wire name ({@link EventType#wireName()})
 * @param executionId null until B7
 * @param payload a JSON object, as text; it can hold untrusted text
 */
public record EventRecord(
    long id, String type, Instant occurredAt, UUID taskId, UUID executionId, String payload) {}
