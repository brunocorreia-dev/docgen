package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * The {@code Event} schema: the {@code data} of one SSE message.
 *
 * @param id the SSE id: the event's position in the log as 16 zero-padded decimal digits, so ids
 *     sort the same way as text and as numbers
 * @param payload a JSON object; its text fields can hold untrusted text
 */
public record EventView(
    String id, String type, String timestamp, String taskId, String executionId, JsonNode payload) {

  /** Wire name of the event that tells a client to reload instead of replaying. */
  public static final String STREAM_RESET = "stream.reset";

  public static EventView of(EventRecord event, JsonNode payload) {
    return new EventView(
        id(event.id()),
        event.type(),
        event.occurredAt().toString(),
        text(event.taskId()),
        text(event.executionId()),
        payload);
  }

  /**
   * A {@code stream.reset}. Its id is the newest event's, so a client that reconnects after it
   * resumes from there.
   */
  public static EventView reset(long newest, UUID taskId, Instant now, JsonNode emptyPayload) {
    return new EventView(
        id(newest), STREAM_RESET, now.toString(), text(taskId), null, emptyPayload);
  }

  public static String id(long position) {
    return String.format(Locale.ROOT, "%016d", position);
  }

  private static String text(UUID id) {
    return id == null ? null : id.toString();
  }
}
