package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the agents did on each task: a row and an SSE event per action, in one transaction, so the
 * live view and the history never disagree.
 *
 * <p>Only the thread that works on a task writes its activity, so the next sequence number is read
 * without a lock; the unique constraint would refuse a second writer.
 */
@Service
public class AgentActivityLog {

  /** Most lines {@link #list} returns. */
  public static final int MAX_LIMIT = 200;

  private final AgentActivityRepository activities;
  private final TaskService tasks;
  private final EventLog events;
  private final AuditService audit;
  private final Clock clock;

  AgentActivityLog(
      AgentActivityRepository activities,
      TaskService tasks,
      EventLog events,
      AuditService audit,
      Clock clock) {
    this.activities = activities;
    this.tasks = tasks;
    this.events = events;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * The activity of a task after a position, oldest first.
   *
   * @param after the last sequence number already seen, or 0
   */
  @Transactional(readOnly = true)
  public List<AgentActivityInfo> list(UUID taskId, int after, int limit) {
    if (after < 0 || limit < 1 || limit > MAX_LIMIT) {
      throw new IllegalArgumentException("after must be 0 or more, limit 1 to " + MAX_LIMIT);
    }
    tasks.get(taskId);
    return activities
        .findByTaskIdAndSequenceGreaterThanOrderBySequenceAsc(taskId, after, Limit.of(limit))
        .stream()
        .map(AgentActivity::toInfo)
        .toList();
  }

  @Transactional
  public void started(UUID taskId, AgentDefinition agent, String activity) {
    work(taskId, agent, ActivityKind.STARTED, activity);
  }

  @Transactional
  public void finished(UUID taskId, AgentDefinition agent, String activity) {
    work(taskId, agent, ActivityKind.FINISHED, activity);
  }

  /**
   * Records a tool call. A refused one is also audited: it is the trace of a model that asked for
   * more than it was given, by mistake or because something it read told it to.
   */
  @Transactional
  public void tool(
      UUID taskId, AgentDefinition agent, String tool, ToolOutcome outcome, String summary) {
    String name = clean(tool, AgentActivity.MAX_TOOL_LENGTH);
    String text = clean(summary, AgentActivity.MAX_SUMMARY_LENGTH);
    save(taskId, agent, ActivityKind.TOOL, name, outcome, text);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("agentId", agent.id());
    payload.put("tool", name);
    payload.put("outcome", outcome.name());
    payload.put("summary", text);
    events.append(EventType.TOOL_RESULT, taskId, payload);
    if (outcome == ToolOutcome.REFUSED) {
      TaskInfo task = tasks.get(taskId);
      audit.record(
          Actor.AGENT,
          "TOOL_REFUSED",
          task.projectId(),
          taskId,
          Map.of("agent", agent.id(), "tool", name));
    }
  }

  private void work(UUID taskId, AgentDefinition agent, ActivityKind kind, String activity) {
    String text = clean(activity, AgentActivity.MAX_SUMMARY_LENGTH);
    save(taskId, agent, kind, null, null, text);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("agentId", agent.id());
    payload.put("activity", text);
    payload.put("status", kind.name());
    events.append(EventType.AGENT_ACTIVITY, taskId, payload);
  }

  private void save(
      UUID taskId,
      AgentDefinition agent,
      ActivityKind kind,
      String tool,
      ToolOutcome outcome,
      String summary) {
    int sequence =
        activities.findTopByTaskIdOrderBySequenceDesc(taskId).map(AgentActivity::sequence).orElse(0)
            + 1;
    activities.save(
        new AgentActivity(
            taskId, sequence, agent.id(), kind, tool, outcome, summary, clock.instant()));
  }

  /** One line, without secrets: a model may repeat in an argument what it read in a file. */
  private static String clean(String text, int max) {
    String line = SecretRedactor.redact(text).text().replaceAll("[\\r\\n\\t]+", " ").strip();
    return TaskText.clean(line, max);
  }
}
