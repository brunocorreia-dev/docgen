package io.github.brunocorreiadev.docgen.api.executions;

import io.github.brunocorreiadev.docgen.api.model.ExecutionLogLineView;
import io.github.brunocorreiadev.docgen.api.model.ExecutionView;
import io.github.brunocorreiadev.docgen.api.model.OperationDetailView;
import io.github.brunocorreiadev.docgen.api.model.OperationView;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Executions} resources: starting the approved plan of a task and following it. Deciding
 * on an operation is {@code POST /tasks/{taskId}/approve} or {@code reject}, with kind {@code
 * OPERATION} and the operation's number, the same way as for a plan.
 */
@RestController
@RequestMapping("/api/v1")
class ExecutionsController {

  private final ExecutionService executions;

  ExecutionsController(ExecutionService executions) {
    this.executions = executions;
  }

  /** 201 with the execution; the agents go on in the background. */
  @PostMapping("/tasks/{taskId}/execute")
  ResponseEntity<ExecutionView> execute(@PathVariable UUID taskId) {
    ExecutionInfo started = executions.start(taskId);
    return ResponseEntity.created(URI.create("/api/v1/executions/" + started.id()))
        .body(ExecutionView.of(started));
  }

  @GetMapping("/tasks/{taskId}/executions")
  List<ExecutionView> list(@PathVariable UUID taskId) {
    return executions.list(taskId).stream().map(ExecutionView::of).toList();
  }

  @GetMapping("/executions/{executionId}")
  ExecutionView get(@PathVariable UUID executionId) {
    return ExecutionView.of(executions.get(executionId));
  }

  @GetMapping("/executions/{executionId}/log")
  List<ExecutionLogLineView> log(
      @PathVariable UUID executionId,
      @RequestParam(defaultValue = "0") @Min(0) int after,
      @RequestParam(defaultValue = "100") @Min(1) @Max(ExecutionService.MAX_LOG_LIMIT) int limit) {
    return executions.log(executionId, after, limit).stream()
        .map(ExecutionLogLineView::of)
        .toList();
  }

  @GetMapping("/tasks/{taskId}/operations")
  List<OperationView> operations(@PathVariable UUID taskId) {
    return executions.operations(taskId).stream().map(OperationView::of).toList();
  }

  /** What the user reads before deciding: the diffs of the files, or the command. */
  @GetMapping("/tasks/{taskId}/operations/{number}")
  OperationDetailView operation(@PathVariable UUID taskId, @PathVariable int number) {
    return OperationDetailView.of(
        executions.operation(taskId, number), executions.changes(taskId, number));
  }
}
