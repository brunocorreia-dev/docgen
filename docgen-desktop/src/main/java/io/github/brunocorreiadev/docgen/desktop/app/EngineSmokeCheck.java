package io.github.brunocorreiadev.docgen.desktop.app;

import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics;
import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics.EchoOutcome;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Engine part of the packaging smoke test (EP03-T11): waits until the engine started by the
 * application settles, then sends one echo through it.
 *
 * <p>Logs {@value #ENGINE_OK} with the engine's pid on success, so the smoke script can also check
 * that the process is gone after the application exits; logs {@value #ENGINE_FAILED} otherwise.
 */
final class EngineSmokeCheck {

  static final String ENGINE_OK = "DOCGEN_SMOKE_ENGINE_OK";
  static final String ENGINE_FAILED = "DOCGEN_SMOKE_ENGINE_FAILED";
  static final String TEXT = "smoke";

  private static final Logger log = LoggerFactory.getLogger(EngineSmokeCheck.class);

  private final EngineProcessManager engine;
  private final EngineDiagnostics diagnostics;
  private final Duration timeout;

  EngineSmokeCheck(EngineProcessManager engine, EngineDiagnostics diagnostics, Duration timeout) {
    this.engine = Objects.requireNonNull(engine, "engine");
    this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    this.timeout = Objects.requireNonNull(timeout, "timeout");
  }

  /** Runs the check; blocks, so call it off the UI thread. Returns true when it passed. */
  boolean run() {
    EngineStatus settled = awaitSettled();
    if (!settled.available()) {
      log.error("{} state={} detail={}", ENGINE_FAILED, settled.state(), settled.detail());
      return false;
    }
    try {
      EchoOutcome outcome = diagnostics.echo(TEXT, token -> {});
      if (!TEXT.equals(outcome.text())) {
        log.error("{} echo returned other text", ENGINE_FAILED);
        return false;
      }
      long pid = engine.pid().orElse(-1L);
      log.info("{} version={} pid={}", ENGINE_OK, settled.engineVersion(), pid);
      System.out.println(ENGINE_OK + " pid=" + pid);
      return true;
    } catch (RuntimeException e) {
      log.error("{} echo failed: {}", ENGINE_FAILED, e.toString());
      return false;
    }
  }

  /** Waits for a state that will not change on its own: available, failed or not configured. */
  private EngineStatus awaitSettled() {
    CompletableFuture<EngineStatus> settled = new CompletableFuture<>();
    engine.addStatusListener(status -> {
      if (isSettled(status)) {
        settled.complete(status);
      }
    });
    EngineStatus current = engine.status();
    if (isSettled(current)) {
      settled.complete(current);
    }
    try {
      return settled.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      return engine.status();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return engine.status();
    } catch (ExecutionException e) {
      return engine.status();
    }
  }

  private static boolean isSettled(EngineStatus status) {
    return status.state() == State.AVAILABLE
        || status.state() == State.FAILED
        || status.state() == State.NOT_CONFIGURED;
  }
}
