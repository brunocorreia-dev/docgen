package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Start failures, with a stub engine standing in for the broken cases (EP03-T07). */
class EngineStartFailureTest {

  private static EngineStatus start(String mode, Duration handshakeTimeout) {
    try (EngineProcessManager engine =
        new EngineProcessManager(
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
  void aMissingExecutableIsAFailedStart() {
    EngineStatus status = start(List.of("/nonexistent/docgen-engine"), Duration.ofSeconds(5));

    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("could not be launched");
  }

  private static EngineStatus start(List<String> command, Duration handshakeTimeout) {
    try (EngineProcessManager engine =
        new EngineProcessManager(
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
    try (EngineProcessManager engine =
        new EngineProcessManager(properties, OperatingSystem.current())) {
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
}
