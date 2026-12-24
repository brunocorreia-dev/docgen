package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Start failures, with a stub engine standing in for the broken cases (EP03-T07). */
class EngineStartFailureTest {

  private static EngineStatus start(String mode, Duration handshakeTimeout) {
    try (EngineProcessManager engine =
        TestEngines.manager(
            TestEngines.properties(
                TestEngines.stub(mode), 0, Duration.ofMillis(100), handshakeTimeout))) {
      EngineStatus status = engine.start();
      assertThat(engine.pid()).as("no process left after a failed start").isEmpty();
      return status;
    }
  }

  @Test
  void anIncompatibleContractIsRefused() {
    EngineStatus status = start("contract-2", Duration.ofSeconds(30));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("CONTRACT_MISMATCH").contains("2.0");
  }

  @Test
  void aMissingHandshakeExpires() {
    long started = System.nanoTime();

    EngineStatus status = start("silent", Duration.ofSeconds(2));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("no handshake within 2 s");
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(15));
  }

  @Test
  void aFailedHandshakeIsReported() {
    EngineStatus status = start("failed", Duration.ofSeconds(30));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("INTERNAL_ERROR").contains("stub cannot start");
  }

  @Test
  void aHandshakeOutsideTheContractIsRefused() {
    EngineStatus status = start("garbage", Duration.ofSeconds(30));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("breaks the contract");
  }

  @Test
  void anEngineThatExitsBeforeTheHandshakeIsReported() {
    EngineStatus status = start("exit", Duration.ofSeconds(30));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("exited before the handshake");
  }

  @Test
  void theTokenGoesThroughStdinOnly() {
    // The stub checks stdin, its arguments and its environment, then answers with port 1, so a
    // start that reaches the health check proves the token arrived only through stdin.
    EngineStatus status = start("check-token", Duration.ofSeconds(30));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).startsWith("health check failed");
  }

  @Test
  void theEngineRunsInTheFolderItIsGiven(@TempDir Path folder) throws Exception {
    EngineProperties properties =
        TestEngines.properties(
            TestEngines.stub("where"), 0, Duration.ofMillis(100), Duration.ofSeconds(30));
    try (EngineProcessManager engine = new EngineProcessManager(properties, folder)) {
      assertThat(engine.start().detail())
          .contains("runs in " + folder.toRealPath().toUri())
          .doesNotContain(Path.of("").toRealPath().toUri().toString());
    }
  }

  @Test
  void aRelativeProgramIsTheOneOfTheFolderTheUserWroteItIn() {
    // The engine runs elsewhere, so the path is resolved before.
    assertThat(command("tools/python", "-m", "docgen_ai"))
        .containsExactly(Path.of("tools", "python").toAbsolutePath().toString(), "-m", "docgen_ai");
    // A bare name is found in the PATH, and an absolute path is already right.
    assertThat(command("python", "-m", "docgen_ai")).startsWith("python");
    String absolute = Path.of("tools", "python").toAbsolutePath().toString();
    assertThat(command(absolute)).containsExactly(absolute);
  }

  private static List<String> command(String... command) {
    return EngineCommand.resolve(
            TestEngines.properties(List.of(command)), OperatingSystem.current())
        .orElseThrow();
  }

  @Test
  void aMissingExecutableIsAFailedStart() {
    EngineStatus status = start(List.of("/nonexistent/docgen-engine"), Duration.ofSeconds(5));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("could not be launched");
  }

  private static EngineStatus start(List<String> command, Duration handshakeTimeout) {
    try (EngineProcessManager engine =
        TestEngines.manager(
            TestEngines.properties(command, 0, Duration.ofMillis(100), handshakeTimeout))) {
      return engine.start();
    }
  }

  @Test
  void withoutCommandOrPackagedEngineNothingIsStarted(@TempDir Path empty) {
    EngineProperties properties =
        new EngineProperties(
            List.of(),
            empty,
            true,
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            0,
            Duration.ofSeconds(1),
            null);
    try (EngineProcessManager engine = TestEngines.manager(properties)) {
      assertThat(engine.start().state()).isEqualTo(State.NOT_CONFIGURED);
    }
  }

  @Test
  void engineDoesNotInheritInterpreterLoaderProxyOrTelemetryVariables() {
    assertThat(
            List.of(
                "PYTHONPATH",
                "PYTHONSTARTUP",
                "pythonhome",
                "OTEL_EXPORTER_OTLP_ENDPOINT",
                "OTEL_TRACES_EXPORTER",
                "FASTAPI_OTEL_AUTO_CONFIGURE",
                "LD_PRELOAD",
                "LD_AUDIT",
                "DYLD_INSERT_LIBRARIES",
                "https_proxy",
                "HTTP_PROXY",
                "ALL_PROXY"))
        .allMatch(EngineProcessManager::isRemovedFromEngineEnvironment);
    assertThat(List.of("PATH", "HOME", "SystemRoot", "TEMP", "LANG", "HOTEL", "NO_PROXY"))
        .noneMatch(EngineProcessManager::isRemovedFromEngineEnvironment);
  }

  @Test
  void stoppingDuringTheHandshakeEndsTheStartAtOnce() throws Exception {
    // A Ctrl+C in the CLI or closing the desktop window while the engine starts: stop must not
    // wait for the handshake timeout, and no engine process may outlive the stop.
    try (EngineProcessManager engine =
        TestEngines.manager(
            TestEngines.properties(
                TestEngines.stub("silent"), 0, Duration.ofMillis(100), Duration.ofSeconds(60)))) {
      CompletableFuture<EngineStatus> starting = CompletableFuture.supplyAsync(engine::start);
      long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
      while (engine.status().state() != State.STARTING && System.nanoTime() < deadline) {
        Thread.sleep(20);
      }
      assertThat(engine.status().state()).isEqualTo(State.STARTING);
      Thread.sleep(500); // let the process start and the handshake wait begin

      long stopped = System.nanoTime();
      engine.stop();

      assertThat(Duration.ofNanos(System.nanoTime() - stopped)).isLessThan(Duration.ofSeconds(15));
      assertThat(starting.get(15, TimeUnit.SECONDS).state()).isNotEqualTo(State.AVAILABLE);
      assertThat(engine.status().state()).isEqualTo(State.STOPPED);
      assertThat(engine.pid()).isEmpty();
      assertThat(ProcessHandle.current().descendants().filter(ProcessHandle::isAlive))
          .as("the starting engine was killed")
          .isEmpty();
    }
  }
}
