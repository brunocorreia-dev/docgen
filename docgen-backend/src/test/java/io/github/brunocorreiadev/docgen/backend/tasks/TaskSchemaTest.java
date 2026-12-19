package io.github.brunocorreiadev.docgen.backend.tasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The invariants V5 keeps in the database itself, under the code: a row the state machine would
 * never write is refused even if a bug, or a hand-made SQL statement, tries.
 */
class TaskSchemaTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static JdbcTemplate jdbc;
  private static UUID project;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    jdbc = backend.bean(JdbcTemplate.class);
    Path repository = Files.createDirectories(temp.resolve("repo"));
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void aTaskInAKnownStateIsAccepted() {
    assertThat(insertTask("CREATED", null, null)).isOne();
    assertThat(insertTask("FAILED", "INTERRUPTED", true)).isOne();
  }

  @Test
  void refusesAnUnknownState() {
    assertThatThrownBy(() -> insertTask("PAUSED", null, null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void aFailureIsRecordedExactlyWhenTheTaskFailed() {
    assertThatThrownBy(() -> insertTask("FAILED", null, null))
        .as("FAILED without a code")
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertTask("EXECUTING", "INTERRUPTED", true))
        .as("a failure on a task that did not fail")
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void aPendingApprovalHasNoDecisionAndADecidedOneHasOne() {
    UUID task = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO task (id, project_id, request, state, completed_steps, correction_count,"
            + " created_at, updated_at, version) VALUES (?, ?, 'r', 'WAITING_APPROVAL', 0, 0,"
            + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
        task,
        project);

    assertThatThrownBy(() -> insertApproval(task, "PENDING", "USER"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertApproval(task, "APPROVED", null))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(insertApproval(task, "APPROVED", "USER")).isOne();
  }

  @Test
  void checkpointsAreTakenOnlyInWorkingStates() {
    UUID task = UUID.randomUUID();
    insertTask(task, "EXECUTING", null, null);

    assertThatThrownBy(() -> insertCheckpoint(task, 1, "WAITING_APPROVAL"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(insertCheckpoint(task, 1, "EXECUTING")).isOne();
  }

  @Test
  void removingTheProjectRemovesItsTasksButKeepsTheAuditTrail() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("other"));
    ProjectService projects = backend.bean(ProjectService.class);
    UUID other = projects.create("other", repository.toString()).id();
    UUID task = UUID.randomUUID();
    // A finished task: the project service refuses to remove a project whose task is not over.
    jdbc.update(
        "INSERT INTO task (id, project_id, request, state, completed_steps, correction_count,"
            + " created_at, updated_at, version) VALUES (?, ?, 'r', 'COMPLETED', 0, 0,"
            + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
        task,
        other);
    jdbc.update(
        "INSERT INTO audit_event (id, occurred_at, actor, action, project_id, task_id)"
            + " VALUES (?, CURRENT_TIMESTAMP, 'USER', 'TASK_CREATED', ?, ?)",
        UUID.randomUUID(),
        other,
        task);

    projects.remove(other);

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE id = ?", Integer.class, task))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE task_id = ?", Integer.class, task))
        .isOne();
  }

  private int insertTask(String state, String failureCode, Boolean recoverable) {
    return insertTask(UUID.randomUUID(), state, failureCode, recoverable);
  }

  private int insertTask(UUID id, String state, String failureCode, Boolean recoverable) {
    return jdbc.update(
        "INSERT INTO task (id, project_id, request, state, completed_steps, correction_count,"
            + " failure_code, failure_recoverable, created_at, updated_at, version)"
            + " VALUES (?, ?, 'r', ?, 0, 0, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)",
        id,
        project,
        state,
        failureCode,
        recoverable);
  }

  private int insertApproval(UUID task, String state, String decidedBy) {
    return jdbc.update(
        "INSERT INTO approval (id, task_id, kind, subject_version, state, requested_at,"
            + " decided_at, decided_by) VALUES (?, ?, 'PLAN', 1, ?, CURRENT_TIMESTAMP, "
            + (decidedBy == null ? "NULL" : "CURRENT_TIMESTAMP")
            + ", ?)",
        UUID.randomUUID(),
        task,
        state,
        decidedBy);
  }

  private int insertCheckpoint(UUID task, int sequence, String state) {
    return jdbc.update(
        "INSERT INTO task_checkpoint (id, task_id, sequence, state, step_key, completed_steps,"
            + " result, touched_files, created_at) VALUES (?, ?, ?, ?, 'step-1', 1, '{}', '{}',"
            + " CURRENT_TIMESTAMP)",
        UUID.randomUUID(),
        task,
        sequence,
        state);
  }
}
