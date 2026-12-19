package io.github.brunocorreiadev.docgen.backend.audit;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The audit trail (B3-T5): who did what, and when. Decisions on tasks (create, approve, reject,
 * cancel, resume, fail) and writes outside the database are recorded here; the state history of a
 * task stays in {@code task_transition}.
 *
 * <p>The detail is for identifiers, versions, paths and hashes only. It is never a place for file
 * contents, prompts, model output or secrets: the trail is kept for as long as the database, and
 * outlives the projects and tasks it mentions.
 */
@Service
public class AuditService {

  /**
   * Upper bound of the serialized detail; a larger one is a bug in the caller, not data to keep.
   */
  static final int MAX_DETAIL_LENGTH = 10_000;

  private static final Pattern ACTION = Pattern.compile("[A-Z][A-Z0-9_]{0,49}");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<LinkedHashMap<String, Object>> DETAIL =
      new TypeReference<>() {};

  private final AuditEventRepository events;
  private final Clock clock;

  AuditService(AuditEventRepository events, Clock clock) {
    this.events = events;
    this.clock = clock;
  }

  /**
   * Records an action in the caller's transaction: if the action rolls back, so does its record.
   *
   * @param action stable upper-case code, e.g. {@code APPROVAL_GRANTED}
   * @param detail values of simple types (text, numbers, booleans, UUIDs, lists of them)
   */
  @Transactional
  public AuditEventInfo record(
      Actor actor, String action, UUID projectId, UUID taskId, Map<String, ?> detail) {
    Objects.requireNonNull(actor, "actor");
    if (action == null || !ACTION.matcher(action).matches()) {
      throw new IllegalArgumentException("Invalid audit action: " + action);
    }
    AuditEvent event =
        new AuditEvent(
            UUID.randomUUID(), clock.instant(), actor, action, projectId, taskId, write(detail));
    return events.save(event).toInfo();
  }

  /**
   * Records an action that already happened outside the database, such as a file written to disk,
   * in a transaction of its own: a rollback of the caller cannot erase the record of what was done.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public AuditEventInfo recordCompleted(
      Actor actor, String action, UUID projectId, UUID taskId, Map<String, ?> detail) {
    return record(actor, action, projectId, taskId, detail);
  }

  /** The trail of one task, oldest first. */
  @Transactional(readOnly = true)
  public List<AuditEventInfo> forTask(UUID taskId) {
    return events.findByTaskIdOrderByOccurredAtAscIdAsc(taskId).stream()
        .map(AuditEvent::toInfo)
        .toList();
  }

  /** The trail of one project, oldest first; it may include tasks removed since. */
  @Transactional(readOnly = true)
  public List<AuditEventInfo> forProject(UUID projectId) {
    return events.findByProjectIdOrderByOccurredAtAscIdAsc(projectId).stream()
        .map(AuditEvent::toInfo)
        .toList();
  }

  private static String write(Map<String, ?> detail) {
    if (detail == null || detail.isEmpty()) {
      return null;
    }
    String json;
    try {
      json = JSON.writeValueAsString(detail);
    } catch (JacksonException e) {
      throw new IllegalArgumentException("Audit detail is not serializable", e);
    }
    if (json.length() > MAX_DETAIL_LENGTH) {
      throw new IllegalArgumentException("Audit detail longer than " + MAX_DETAIL_LENGTH);
    }
    return json;
  }

  static Map<String, Object> parse(String json) {
    if (json == null) {
      return Map.of();
    }
    return JSON.readValue(json, DETAIL);
  }
}
