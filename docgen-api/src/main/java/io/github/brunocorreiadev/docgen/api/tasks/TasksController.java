package io.github.brunocorreiadev.docgen.api.tasks;

import io.github.brunocorreiadev.docgen.api.model.ApprovalDecision;
import io.github.brunocorreiadev.docgen.api.model.PlanView;
import io.github.brunocorreiadev.docgen.api.model.RejectionDecision;
import io.github.brunocorreiadev.docgen.api.model.TaskPageView;
import io.github.brunocorreiadev.docgen.api.model.TaskTransitionView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.backend.tasks.ApprovalKind;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Tasks} resources: reading tasks and the user's decisions on them, on the same {@link
 * TaskService} as {@code docgen task} and {@code docgen plan}.
 *
 * <p>Nothing here creates a task or makes one progress: {@code POST /tasks} is {@code x-status:
 * planned} until the agents exist (B7), because a task created now would wait in {@code CREATED}
 * with nothing to pick it up. Every state change goes through the Core's state machine, which
 * refuses a transition the task's state does not allow ({@code 409 INVALID_STATE}).
 */
@RestController
@RequestMapping("/api/v1/tasks")
class TasksController {

  private final TaskService tasks;

  TasksController(TaskService tasks) {
    this.tasks = tasks;
  }

  @GetMapping
  TaskPageView list(
      @RequestParam(required = false) @Size(max = 1024) String cursor,
      @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit,
      @RequestParam(required = false) UUID projectId,
      @RequestParam(name = "state", required = false) List<TaskState> states,
      @RequestParam(required = false)
          @Size(min = 1, max = 36)
          @Pattern(regexp = "[0-9a-fA-F-]*", message = "must hold only hex digits and dashes")
          String idPrefix,
      @RequestParam(defaultValue = "createdAt")
          @Pattern(regexp = "createdAt|updatedAt", message = "must be createdAt or updatedAt")
          String sort,
      @RequestParam(defaultValue = "desc")
          @Pattern(regexp = "asc|desc", message = "must be asc or desc")
          String order) {
    TaskQuery query =
        new TaskQuery(
            projectId,
            states == null || states.isEmpty() ? null : EnumSet.copyOf(states),
            idPrefix,
            sort.equals("updatedAt") ? TaskQuery.Sort.UPDATED_AT : TaskQuery.Sort.CREATED_AT,
            order.equals("desc"),
            limit,
            cursor);
    return TaskPageView.of(tasks.list(query));
  }

  @GetMapping("/{taskId}")
  TaskView get(@PathVariable UUID taskId) {
    return TaskView.of(tasks.get(taskId));
  }

  /** The audit trail of the task's states, oldest first. */
  @GetMapping("/{taskId}/transitions")
  List<TaskTransitionView> transitions(@PathVariable UUID taskId) {
    return tasks.transitions(taskId).stream().map(TaskTransitionView::of).toList();
  }

  /** The latest plan; 404 before the Planner submitted the first one. */
  @GetMapping("/{taskId}/plan")
  PlanView plan(@PathVariable UUID taskId) {
    return PlanView.of(tasks.plan(taskId));
  }

  @PostMapping("/{taskId}/approve")
  TaskView approve(@PathVariable UUID taskId, @Valid @RequestBody ApprovalDecision body) {
    return TaskView.of(tasks.approve(taskId, ApprovalKind.valueOf(body.kind()), body.version()));
  }

  @PostMapping("/{taskId}/reject")
  TaskView reject(@PathVariable UUID taskId, @Valid @RequestBody RejectionDecision body) {
    return TaskView.of(
        tasks.reject(taskId, ApprovalKind.valueOf(body.kind()), body.version(), body.comment()));
  }

  /**
   * 202: from B7 a running step only stops at its next check, so the answer may still show the task
   * working. Before B7 nothing runs and the answer already shows {@code CANCELLED}; the client
   * reads the state from the body either way.
   */
  @PostMapping("/{taskId}/cancel")
  ResponseEntity<TaskView> cancel(@PathVariable UUID taskId) {
    return ResponseEntity.accepted().body(TaskView.of(tasks.cancel(taskId)));
  }

  /** Only a recoverable failure resumes; files changed meanwhile answer 409 RESUME_CONFLICT. */
  @PostMapping("/{taskId}/resume")
  TaskView resume(@PathVariable UUID taskId) {
    return TaskView.of(tasks.resume(taskId));
  }
}
