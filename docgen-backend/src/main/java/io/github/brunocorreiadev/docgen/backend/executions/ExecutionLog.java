package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Writes the lines of an execution's log, each with its SSE event, in the caller's transaction. The
 * caller holds the task's lock, so the next sequence number is free.
 */
@Component
class ExecutionLog {

  private final ExecutionLogRepository lines;
  private final EventLog events;
  private final Clock clock;

  ExecutionLog(ExecutionLogRepository lines, EventLog events, Clock clock) {
    this.lines = lines;
    this.events = events;
    this.clock = clock;
  }

  void add(Execution execution, LogLevel level, String message) {
    int sequence =
        lines
                .findTopByExecutionIdOrderBySequenceDesc(execution.id())
                .map(ExecutionLogLine::sequence)
                .orElse(0)
            + 1;
    String text = TaskText.clean(message, ExecutionLogLine.MAX_MESSAGE_LENGTH);
    lines.save(new ExecutionLogLine(execution.id(), sequence, level, text, clock.instant()));
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("level", level.name());
    payload.put("message", text);
    events.append(EventType.EXECUTION_LOG, execution.taskId(), execution.id(), payload);
  }

  void stepStarted(Execution execution, ExecutionStep step) {
    events.append(EventType.TASK_STEP_STARTED, execution.taskId(), execution.id(), payload(step));
  }

  void stepCompleted(Execution execution, ExecutionStep step) {
    Map<String, Object> payload = payload(step);
    payload.put("outcome", step.state().name());
    events.append(EventType.TASK_STEP_COMPLETED, execution.taskId(), execution.id(), payload);
  }

  void progress(Execution execution, int completed, int total, String message) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("completedSteps", completed);
    payload.put("totalSteps", total);
    payload.put("message", message);
    events.append(EventType.TASK_PROGRESS, execution.taskId(), execution.id(), payload);
  }

  private static Map<String, Object> payload(ExecutionStep step) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("index", step.index());
    payload.put("title", step.title());
    return payload;
  }
}
