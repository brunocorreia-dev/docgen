package io.github.brunocorreiadev.docgen.backend.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisException.Reason;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Analyses a client asks for and follows by id, with the real engine and the fake provider. */
@Timeout(120)
class AnalysisRunsTest {

  @TempDir Path temp;
  private BackendContext backend;
  private AnalysisRuns runs;
  private UUID project;

  @BeforeEach
  void start() throws IOException {
    backend = AiTestBackend.start(temp.resolve("data"));
    runs = backend.bean(AnalysisRuns.class);
    Path repository = AnalysisServiceTest.sampleRepository(temp);
    project = backend.bean(ProjectService.class).create("Sample", repository.toString()).id();
  }

  @AfterEach
  void stop() {
    backend.close();
  }

  private AnalysisInfo ended(UUID analysis) throws InterruptedException {
    while (true) {
      AnalysisInfo now = runs.get(project, analysis);
      if (now.state().isFinal()) {
        return now;
      }
      Thread.sleep(50);
    }
  }

  /** Keeps the lane busy, so that what is queued behind it stays queued. */
  private CountDownLatch busyLane() {
    CountDownLatch release = new CountDownLatch(1);
    backend
        .bean(AiOperations.class)
        .submit(
            Lane.INFERENCE,
            null,
            "TEST",
            null,
            null,
            (client, id, events) -> {
              try {
                return release.await(60, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
            },
            null);
    return release;
  }

  private static void assertRefused(Runnable call, Reason reason) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            AnalysisException.class, e -> assertThat(e.reason()).isEqualTo(reason));
  }

  @Test
  void startsAStoppedEngineAndEndsWithTheReport() throws Exception {
    EngineProcessManager engine = backend.bean(EngineProcessManager.class);
    engine.stop();
    EventLog events = backend.bean(EventLog.class);
    long before = events.newest();

    AnalysisInfo asked = runs.start(project, null);
    AnalysisInfo over = ended(asked.id());

    assertThat(asked.model()).isEqualTo(AiTestBackend.MODEL);
    assertThat(over.state()).as(over.toString()).isEqualTo(OperationState.SUCCEEDED);
    assertThat(over.progress()).isNull();
    assertThat(over.failureCode()).isNull();
    assertThat(over.report().result().narrative().summary()).isNotBlank();
    assertThat(over.report().context().excluded()).extracting("path").contains(".env");
    assertThat(engine.status().state()).isEqualTo(EngineStatus.State.AVAILABLE);
    assertThat(runs.list(project))
        .singleElement()
        .satisfies(listed -> {
          assertThat(listed.id()).isEqualTo(asked.id());
          assertThat(listed.report()).isNull();
        });

    List<EventRecord> told = events.after(before, events.newest(), null, 50);
    assertThat(told)
        .extracting(EventRecord::type)
        .containsOnly("analysis.state_changed")
        .hasSize(3);
    assertThat(told.get(0).payload()).contains("PENDING", asked.id().toString());
    assertThat(told.get(1).payload()).contains("RUNNING");
    assertThat(told.get(2).payload()).contains("SUCCEEDED", project.toString());
  }

  @Test
  void aProjectIsAnalyzedOnceAtATimeAndAQueuedAnalysisCanBeCancelled() throws Exception {
    CountDownLatch lane = busyLane();
    AnalysisInfo queued = runs.start(project, null);
    assertThat(queued.state()).isEqualTo(OperationState.PENDING);

    assertRefused(() -> runs.start(project, null), Reason.ANALYSIS_RUNNING);
    assertThat(runs.cancel(project, queued.id()).state()).isEqualTo(OperationState.CANCELLED);
    assertRefused(() -> runs.cancel(project, queued.id()), Reason.ANALYSIS_OVER);

    AnalysisInfo next = runs.start(project, null);
    lane.countDown();
    assertThat(ended(next.id()).state()).isEqualTo(OperationState.SUCCEEDED);
    assertThat(runs.list(project))
        .extracting(AnalysisInfo::id)
        .containsExactly(next.id(), queued.id());
  }

  @Test
  void refusesWhatCannotStart() {
    assertRefused(() -> runs.start(project, "bad name;rm"), Reason.INVALID_MODEL);
    backend.bean(SettingsService.class).set(Settings.AI_MODEL, "");
    assertRefused(() -> runs.start(project, null), Reason.MODEL_NOT_CHOSEN);
    assertRefused(() -> runs.get(project, UUID.randomUUID()), Reason.ANALYSIS_NOT_FOUND);
    assertThatThrownBy(() -> runs.start(UUID.randomUUID(), "some-model"))
        .isInstanceOf(WorkspaceException.class);
    assertThatThrownBy(() -> runs.list(UUID.randomUUID())).isInstanceOf(WorkspaceException.class);
    assertThat(runs.list(project)).isEmpty();
  }

  /** The analysis of one project is not there for whoever asks through another one. */
  @Test
  void anAnalysisIsReadOnlyThroughItsProject() throws Exception {
    AnalysisInfo asked = runs.start(project, null);
    ended(asked.id());
    assertRefused(() -> runs.get(UUID.randomUUID(), asked.id()), Reason.ANALYSIS_NOT_FOUND);
  }
}
