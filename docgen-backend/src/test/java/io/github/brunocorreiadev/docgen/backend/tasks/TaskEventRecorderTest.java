package io.github.brunocorreiadev.docgen.backend.tasks;

import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.plan;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The events the GUI receives for each transition (frontend-integration, section 5.1). */
class TaskEventRecorderTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir static Path temp;

  private static BackendContext backend;
  private static TaskService tasks;
  private static TaskWorkflow workflow;
  private static EventLog log;
  private static UUID project;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    tasks = backend.bean(TaskService.class);
    workflow = backend.bean(TaskWorkflow.class);
    log = backend.bean(EventLog.class);
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void aTaskThatRunsToTheEndTellsEveryStep() {
    UUID task = tasks.create(project, "Add a <b>health</b> endpoint").id();
    workflow.advance(task, TaskState.ANALYZING, null);
    workflow.advance(task, TaskState.PLANNING, null);
    workflow.submitPlan(task, plan());
    tasks.approve(task, ApprovalKind.PLAN, 1);
    workflow.advance(task, TaskState.EXECUTING, null);
    workflow.advance(task, TaskState.VALIDATING, null);
    workflow.advance(task, TaskState.REVIEWING, null);
    workflow.advance(task, TaskState.COMPLETED, "Endpoint added and tested");

    List<EventRecord> events = log.after(0, log.newest(), task, EventLog.MAX_BATCH);
    assertThat(events)
        .extracting(EventRecord::type)
        .containsExactly(
            "task.created",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.state_changed",
            "task.completed");
    // The request is untrusted text and travels as it is; the GUI shows it as text.
    assertThat(payload(events.getFirst()))
        .isEqualTo(
            Map.of("projectId", project.toString(), "request", "Add a <b>health</b> endpoint"));
    assertThat(payload(events.get(3)))
        .containsEntry("from", "PLANNING")
        .containsEntry("to", "WAITING_APPROVAL")
        .containsEntry("actor", "AGENT")
        .containsEntry("reason", "plan v1");
    assertThat(payload(events.get(4)))
        .containsEntry("to", "APPROVED")
        .containsEntry("actor", "USER");
    assertThat(payload(events.getLast())).isEqualTo(Map.of("summary", "Endpoint added and tested"));
    assertThat(events).allSatisfy(event -> assertThat(event.taskId()).isEqualTo(task));
    assertThat(events).extracting(EventRecord::executionId).containsOnlyNulls();
  }

  @Test
  void aFailureCarriesItsCodeAndWhetherItCanBeResumed() {
    UUID task = tasks.create(project, "go").id();
    workflow.advance(task, TaskState.ANALYZING, null);
    workflow.fail(task, "TOOL_FAILED", "The build broke", true, Actor.AGENT);

    List<EventRecord> events = log.after(0, log.newest(), task, EventLog.MAX_BATCH);
    assertThat(events).extracting(EventRecord::type).endsWith("task.state_changed", "task.failed");
    assertThat(payload(events.get(events.size() - 2)))
        .containsEntry("from", "ANALYZING")
        .containsEntry("to", "FAILED")
        .containsEntry("reason", "The build broke");
    assertThat(payload(events.getLast()))
        .isEqualTo(
            Map.of("code", "TOOL_FAILED", "message", "The build broke", "recoverable", true));
  }

  @Test
  void aRefusedTransitionLeavesNoEvent() {
    UUID task = tasks.create(project, "go").id();
    long before = log.newest();

    refused(() -> workflow.advance(task, TaskState.EXECUTING, null), Reason.INVALID_STATE);
    refused(() -> tasks.approve(task, ApprovalKind.PLAN, 1), Reason.INVALID_STATE);

    assertThat(log.newest()).isEqualTo(before);
  }

  @Test
  void aCancelIsAStateChangeByTheUser() {
    UUID task = tasks.create(project, "go").id();
    tasks.cancel(task);

    EventRecord last = log.after(0, log.newest(), task, EventLog.MAX_BATCH).getLast();
    assertThat(last.type()).isEqualTo("task.state_changed");
    assertThat(payload(last))
        .containsEntry("from", "CREATED")
        .containsEntry("to", "CANCELLED")
        .containsEntry("actor", "USER");
  }

  private static Map<String, Object> payload(EventRecord event) {
    return JSON.readValue(event.payload(), new TypeReference<Map<String, Object>>() {});
  }
}
