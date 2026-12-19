package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Turns each {@link TaskTransitioned} into the domain events the GUI follows (D-34, contract {@code
 * EventType}; payloads in frontend-integration, section 5.1).
 *
 * <p>A synchronous listener on purpose: it runs inside the transaction of the transition, so the
 * events commit with it or vanish with its rollback. The payloads carry only what the contract
 * promises; the REST resources remain the source of truth.
 */
@Component
class TaskEventRecorder {

  private final TaskRepository tasks;
  private final EventLog events;

  TaskEventRecorder(TaskRepository tasks, EventLog events) {
    this.tasks = tasks;
    this.events = events;
  }

  @EventListener
  void on(TaskTransitioned transition) {
    if (transition.from() == null) {
      Map<String, Object> created = new LinkedHashMap<>();
      created.put("projectId", transition.projectId().toString());
      created.put("request", task(transition).request());
      events.append(EventType.TASK_CREATED, transition.taskId(), created);
      return;
    }
    Map<String, Object> changed = new LinkedHashMap<>();
    changed.put("from", transition.from().name());
    changed.put("to", transition.to().name());
    changed.put("reason", transition.reason());
    changed.put("actor", transition.actor().name());
    events.append(EventType.TASK_STATE_CHANGED, transition.taskId(), changed);

    if (transition.to() == TaskState.FAILED) {
      Task task = task(transition);
      Map<String, Object> failed = new LinkedHashMap<>();
      failed.put("code", task.failureCode());
      failed.put("message", task.failureMessage());
      failed.put("recoverable", task.failureRecoverable());
      events.append(EventType.TASK_FAILED, transition.taskId(), failed);
    } else if (transition.to() == TaskState.COMPLETED) {
      // Until the Documenter writes reports (B7), the reason of the last transition is the summary.
      Map<String, Object> completed = new LinkedHashMap<>();
      completed.put("summary", transition.reason());
      events.append(EventType.TASK_COMPLETED, transition.taskId(), completed);
    }
  }

  // The task is already in this transaction's persistence context: no query is made.
  private Task task(TaskTransitioned transition) {
    return tasks
        .findById(transition.taskId())
        .orElseThrow(() -> new IllegalStateException("Transition of an unknown task"));
  }
}
