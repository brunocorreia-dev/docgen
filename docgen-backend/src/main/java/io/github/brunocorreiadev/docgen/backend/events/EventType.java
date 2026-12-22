package io.github.brunocorreiadev.docgen.backend.events;

/**
 * The event types the Core stores, by their wire name in the contract ({@code EventType}).
 *
 * <p>{@code stream.reset} is not here: the API sends it to one client when replay is impossible,
 * and it is never stored.
 */
public enum EventType {
  TASK_CREATED("task.created"),
  TASK_STATE_CHANGED("task.state_changed"),
  TASK_STEP_STARTED("task.step_started"),
  TASK_STEP_COMPLETED("task.step_completed"),
  TASK_PROGRESS("task.progress"),
  TASK_FAILED("task.failed"),
  TASK_COMPLETED("task.completed"),
  AGENT_ACTIVITY("agent.activity"),
  TOOL_RESULT("tool.result"),
  EXECUTION_LOG("execution.log"),
  REVIEW_FINISHED("review.finished"),
  ANALYSIS_STATE_CHANGED("analysis.state_changed"),
  MEMORY_NOTE_CHANGED("memory.note_changed"),
  MEMORY_STATUS_CHANGED("memory.status_changed");

  /** Longest wire name the {@code domain_event.type} column accepts. */
  static final int MAX_NAME_LENGTH = 40;

  private final String wireName;

  EventType(String wireName) {
    this.wireName = wireName;
  }

  /** The name in the contract and in the SSE {@code event:} field, such as {@code task.created}. */
  public String wireName() {
    return wireName;
  }
}
