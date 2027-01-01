package io.github.brunocorreiadev.docgen.backend.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.shared.OrderedClock;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionTemplate;

/** The audit trail on the real backend: what it keeps, and what a rollback can and cannot undo. */
class AuditTrailTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static AuditService audit;
  private static ProjectService projects;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    audit = backend.bean(AuditService.class);
    projects = backend.bean(ProjectService.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void aFileWrittenToARepositoryIsRecordedEvenIfTheCallerRollsBack() throws IOException {
    Path repository = Files.createDirectories(temp.resolve("repo"));
    ProjectInfo project = projects.create("app", repository.toString());
    ProjectInfo writable = projects.setRepositoryWriteAllowed(project.id(), true);
    AuthorizedWriter writer = backend.bean(AuthorizedWriter.class);
    TransactionTemplate transaction = backend.bean(TransactionTemplate.class);

    assertThatThrownBy(() ->
            transaction.executeWithoutResult(status -> {
              writer.writeToRepository(writable, "NOTES.md", "hello", null, true);
              throw new IllegalStateException("the caller fails after the write");
            }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(Files.readString(repository.resolve("NOTES.md"))).isEqualTo("hello");
    assertThat(audit.forProject(project.id()))
        .singleElement()
        .satisfies(event -> {
          assertThat(event.action()).isEqualTo("FILE_WRITTEN");
          assertThat(event.actor()).isEqualTo(Actor.USER);
          assertThat(event.detail())
              .containsEntry("path", "NOTES.md")
              .containsEntry("sha256", AuthorizedWriter.sha256("hello"))
              .containsEntry("bytes", 5);
        });
  }

  @Test
  void anActionRecordedInsideARolledBackTransactionLeavesNoRecord() {
    UUID task = UUID.randomUUID();
    TransactionTemplate transaction = backend.bean(TransactionTemplate.class);

    assertThatThrownBy(() ->
            transaction.executeWithoutResult(status -> {
              audit.record(Actor.USER, "TASK_CANCELLED", null, task, Map.of());
              throw new IllegalStateException("the action itself fails");
            }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(audit.forTask(task)).isEmpty();
  }

  @Test
  void whatHappenedInOneTickOfTheSystemClockIsReadInTheOrderItHappened() {
    // On Windows the system clock stands still for a millisecond or more. This one never moves.
    Clock still = Clock.fixed(Instant.parse("2026-12-24T12:00:00Z"), ZoneOffset.UTC);
    AuditEventRepository events = backend.bean(AuditEventRepository.class);
    AuditService trail = new AuditService(events, new OrderedClock(still));
    UUID task = UUID.randomUUID();
    List<String> actions = IntStream.range(0, 50).mapToObj(number -> "ACTION_" + number).toList();

    actions.forEach(action -> trail.record(Actor.SYSTEM, action, null, task, Map.of()));

    assertThat(trail.forTask(task))
        .extracting(AuditEventInfo::action)
        .containsExactlyElementsOf(actions);
  }

  @Test
  void refusesActionsThatAreNotStableCodes() {
    assertThatThrownBy(() -> audit.record(Actor.USER, "file written", null, null, Map.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
