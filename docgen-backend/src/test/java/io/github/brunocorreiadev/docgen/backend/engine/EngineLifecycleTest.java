package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/** Lifecycle with the real Python engine (EP03-T07, Phase 04 criterion 2). */
class EngineLifecycleTest {

  private static void await(String what, Duration limit, BooleanSupplier condition) {
    long deadline = System.nanoTime() + limit.toNanos();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("timed out waiting for: " + what);
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
    }
  }

  private static boolean alive(long pid) {
    return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
  }

  @Test
  void startsAndAnswersAuthenticatedRequests() {
    try (EngineProcessManager engine =
        new EngineProcessManager(TestEngines.properties(TestEngines.pythonEngine()))) {
      EngineStatus status = engine.start();

      assertThat(status.state()).isEqualTo(State.AVAILABLE);
      assertThat(status.engineVersion()).isNotBlank();
      assertThat(engine.client().health().contractVersion()).startsWith("1.");
      assertThat(engine.pid()).isPresent();
    }
  }

  @Test
  void restartsAfterACrashOnANewProcess() {
    List<State> seen = new CopyOnWriteArrayList<>();
    try (EngineProcessManager engine =
        new EngineProcessManager(TestEngines.properties(TestEngines.pythonEngine()))) {
      engine.addStatusListener(status -> seen.add(status.state()));
      engine.start();
      long first = engine.pid().orElseThrow();
      int firstPort = engine.client().port();

      ProcessHandle.of(first).orElseThrow().destroyForcibly();

      await(
          "a restarted engine",
          Duration.ofSeconds(60),
          () -> engine.status().available() && engine.pid().filter(p -> p != first).isPresent());
      // Listeners are told on their own thread, right after the change.
      await(
          "the status changes to reach the listener",
          Duration.ofSeconds(5),
          () -> seen.size() >= 4 && seen.getLast() == State.AVAILABLE);
      assertThat(seen)
          .containsSubsequence(State.AVAILABLE, State.RESTARTING, State.STARTING, State.AVAILABLE);
      assertThat(engine.client().health()).isNotNull();
      assertThat(engine.client().port()).isNotZero();
      assertThat(firstPort).isNotZero();
    }
  }

  @Test
  void givesUpAfterTooManyCrashes() {
    try (EngineProcessManager engine =
        new EngineProcessManager(
            TestEngines.properties(
                TestEngines.pythonEngine(), 1, Duration.ofMillis(100), Duration.ofSeconds(30)))) {
      engine.start();
      long first = engine.pid().orElseThrow();
      ProcessHandle.of(first).orElseThrow().destroyForcibly();
      // Right after the kill the old process can still look alive: wait for a new pid.
      await(
          "the restart",
          Duration.ofSeconds(60),
          () -> engine.status().available() && engine.pid().filter(p -> p != first).isPresent());

      ProcessHandle.of(engine.pid().orElseThrow()).orElseThrow().destroyForcibly();

      await("giving up", Duration.ofSeconds(30), () -> engine.status().state() == State.FAILED);
      assertThat(engine.status().detail()).contains("not restarting");
      assertThatThrownBy(engine::client).isInstanceOf(EngineUnavailableException.class);
    }
  }

  @Test
  void stopLeavesNoProcessBehind() {
    EngineProcessManager engine =
        new EngineProcessManager(TestEngines.properties(TestEngines.pythonEngine()));
    engine.start();
    long pid = engine.pid().orElseThrow();
    List<Long> children =
        ProcessHandle.of(pid).orElseThrow().descendants().map(ProcessHandle::pid).toList();

    engine.close();

    assertThat(alive(pid)).isFalse();
    assertThat(children).noneMatch(EngineLifecycleTest::alive);
    assertThat(engine.status().state()).isEqualTo(State.STOPPED);
  }

  @Test
  void theEngineExitsWhenTheJavaProcessDies() throws IOException, InterruptedException {
    List<String> command =
        new ArrayList<>(
            List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                System.getProperty("java.class.path"),
                EngineHostMain.class.getName()));
    command.addAll(TestEngines.pythonEngine());
    Process host = new ProcessBuilder(command).redirectErrorStream(true).start();
    long enginePid = -1;
    try (BufferedReader out =
        new BufferedReader(new InputStreamReader(host.getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = out.readLine()) != null) {
        if (line.startsWith("engine-pid ")) {
          enginePid = Long.parseLong(line.substring("engine-pid ".length()).trim());
          break;
        }
      }
      assertThat(enginePid).as("engine started by the host JVM").isPositive();
      assertThat(alive(enginePid)).isTrue();

      host.destroyForcibly();
      host.waitFor(10, TimeUnit.SECONDS);

      long orphan = enginePid;
      await("the orphaned engine to exit", Duration.ofSeconds(20), () -> !alive(orphan));
    } finally {
      host.destroyForcibly();
      if (enginePid > 0) {
        ProcessHandle.of(enginePid).ifPresent(ProcessHandle::destroyForcibly);
      }
    }
  }
}
