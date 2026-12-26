package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Handshake;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HandshakeFailed;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HandshakeInput;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HandshakeReady;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.logging.SensitiveDataMasker;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

/**
 * Starts, watches and stops the engine process (ADR 0004).
 *
 * <p>Start: a fresh 256-bit token goes to stdin (never to argv or the environment), the first
 * stdout line must be a {@code ready} handshake with contract MAJOR {@value
 * EngineContract#SUPPORTED_MAJOR}, and an authenticated health check must pass, all within the
 * handshake timeout. An unexpected exit is followed by up to {@code maxRestarts} restarts with
 * exponential backoff. Stop: shutdown request, grace period, then the process and its descendants
 * are killed. If this JVM dies, the engine sees EOF on stdin and exits by itself.
 */
public class EngineProcessManager implements AutoCloseable {

  static final int MAX_HANDSHAKE_LINE = 4096;

  /**
   * Libraries the system loader would inject into the engine ({@code LD_PRELOAD}, {@code LD_AUDIT},
   * and {@code DYLD_*} on macOS), and proxies: the engine reaches only Ollama on this machine and
   * ignores proxies already; removing them keeps it so whatever the HTTP library does.
   */
  private static final Set<String> LOADER_OR_PROXY_VARIABLES =
      Set.of("LD_PRELOAD", "LD_AUDIT", "HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY");

  private static final Duration STABLE_UPTIME = Duration.ofSeconds(60);
  private static final Logger log = LoggerFactory.getLogger(EngineProcessManager.class);
  private static final Logger engineLog = LoggerFactory.getLogger("docgen.engine.process");

  private final EngineProperties properties;
  private final Path folder;
  private final OperatingSystem os;
  private final Optional<List<String>> command;
  private final SecureRandom random = new SecureRandom();
  private final ScheduledExecutorService restarts =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("engine-restart").factory());
  private final List<Consumer<EngineStatus>> listeners = new CopyOnWriteArrayList<>();
  private final ExecutorService notifications =
      Executors.newSingleThreadExecutor(
          Thread.ofPlatform().daemon().name("engine-status").factory());

  private final Object lock = new Object();
  private volatile EngineStatus status;
  private Process process;
  private OutputStream stdin;
  private EngineClient client;
  private long startedAtNanos;
  private int restartsDone;

  private boolean stopping;

  /*
   * start() holds the lock for the whole handshake (up to handshakeTimeout), so a stop() that waited
   * for the lock would wait for the handshake too. Instead stop() counts itself in stopsWaiting and
   * kills the process in `starting`, and launch() gives up when it sees a stop waiting. Each side
   * writes its own field before reading the other's, so at least one of them sees the other.
   */
  private final AtomicInteger stopsWaiting = new AtomicInteger();
  private volatile Process starting;

  /**
   * @param folder where the engine runs, one of DocGen's own. It would otherwise run in the folder
   *     DocGen was started in, usually a repository, and a Python started with {@code -m} looks for
   *     modules there before anywhere else.
   */
  public EngineProcessManager(EngineProperties properties, Path folder) {
    this(properties, folder, OperatingSystem.current(), System::getenv);
  }

  EngineProcessManager(
      EngineProperties properties,
      Path folder,
      OperatingSystem os,
      UnaryOperator<String> environment) {
    this.properties = properties;
    this.folder = folder;
    this.os = os;
    this.command = EngineCommand.resolve(properties, os, environment);
    this.status =
        command.isPresent()
            ? EngineStatus.of(State.STOPPED, null)
            : EngineStatus.of(State.NOT_CONFIGURED, "no engine command or packaged engine found");
  }

  public EngineStatus status() {
    return status;
  }

  /**
   * Called on every status change, in order, on a thread of the manager's own: never while the
   * manager holds its lock, so a listener that waits for another thread cannot block a start, a
   * restart or a stop. Read {@link #status()} for the latest state.
   */
  public void addStatusListener(Consumer<EngineStatus> listener) {
    listeners.add(listener);
  }

  /** The client of the running engine. */
  public EngineClient client() {
    EngineClient current;
    synchronized (lock) {
      current = status.available() ? client : null;
    }
    if (current == null) {
      throw new EngineUnavailableException("engine is not available (" + status.state() + ")");
    }
    return current;
  }

  /** Process id of the running engine, for diagnostics and tests. */
  public Optional<Long> pid() {
    synchronized (lock) {
      return process != null && process.isAlive() ? Optional.of(process.pid()) : Optional.empty();
    }
  }

  /** Starts the engine and blocks until it is available or failed. Call off the UI thread. */
  public EngineStatus start() {
    synchronized (lock) {
      if (command.isEmpty()) {
        return status;
      }
      if (status.state() == State.AVAILABLE || status.state() == State.STARTING) {
        return status;
      }
      stopping = false;
      restartsDone = 0;
      launch();
      return status;
    }
  }

  private void launch() {
    setStatus(EngineStatus.of(State.STARTING, null));
    Process started = null;
    try {
      Launched launched = startProcess();
      started = launched.process();
      starting = started;
      if (stopsWaiting.get() > 0) {
        // A stop() is waiting for the lock and may have looked before `starting` was set: give up
        // here instead of making it wait for a handshake nobody wants.
        throw new EngineStartException("stopped while starting");
      }
      HandshakeReady ready = handshake(started);
      EngineClient startedClient = new EngineClient(ready.port(), launched.token(), properties);
      try {
        startedClient.health();
      } catch (RuntimeException e) {
        startedClient.close();
        throw new EngineStartException("health check failed: " + e.getMessage(), e);
      }
      process = started;
      client = startedClient;
      startedAtNanos = System.nanoTime();
      Process watched = started;
      started.onExit().thenAccept(exited -> onExit(watched));
      log.info(
          "Engine {} available on 127.0.0.1:{} (contract {}, pid {})",
          ready.engineVersion(),
          ready.port(),
          ready.contractVersion(),
          started.pid());
      setStatus(new EngineStatus(State.AVAILABLE, null, ready.engineVersion()));
    } catch (EngineStartException e) {
      if (stopsWaiting.get() > 0) {
        log.info("Engine start abandoned: DocGen is stopping the engine");
      } else {
        log.warn("Engine did not start: {}", e.getMessage());
      }
      if (started != null) {
        kill(started);
      }
      setStatus(EngineStatus.of(State.FAILED, e.getMessage()));
    } finally {
      starting = null;
    }
  }

  /**
   * Variables the engine process does not inherit. {@code PYTHON*} (for example {@code PYTHONPATH}
   * or {@code PYTHONSTARTUP}) could make the interpreter load other code; {@code OTEL_*} and {@code
   * FASTAPI_*} configure telemetry export, which the engine keeps off (local-first).
   */
  static boolean isRemovedFromEngineEnvironment(String name) {
    String upper = name.toUpperCase(Locale.ROOT);
    return upper.startsWith("PYTHON")
        || upper.startsWith("OTEL_")
        || upper.startsWith("FASTAPI_")
        || LOADER_OR_PROXY_VARIABLES.contains(upper)
        || upper.startsWith("DYLD_");
  }

  /** A started process and its token; the token is handed only to the client, never logged. */
  private record Launched(Process process, String token) {}

  private Launched startProcess() {
    byte[] secret = new byte[32];
    random.nextBytes(secret);
    String token = HexFormat.of().formatHex(secret);
    ProcessBuilder builder = new ProcessBuilder(command.orElseThrow());
    builder.directory(folder.toFile());
    Map<String, String> environment = builder.environment();
    environment.keySet().removeIf(EngineProcessManager::isRemovedFromEngineEnvironment);
    Process started;
    try {
      EngineCommand.requireFound(command.orElseThrow(), os);
      started = builder.start();
    } catch (IOException e) {
      throw new EngineStartException("engine could not be launched: " + e.getMessage(), e);
    }
    stdin = started.getOutputStream();
    try {
      stdin.write(
          (EngineContract.JSON.writeValueAsString(new HandshakeInput(token, properties.ollamaUrl()))
                  + "\n")
              .getBytes(StandardCharsets.UTF_8));
      stdin.flush();
    } catch (IOException e) {
      kill(started);
      throw new EngineStartException("engine closed its stdin during the handshake", e);
    }
    pump(started.getErrorStream(), "engine-stderr");
    return new Launched(started, token);
  }

  private HandshakeReady handshake(Process started) {
    CompletableFuture<String> firstLine = new CompletableFuture<>();
    Thread.ofPlatform()
        .daemon()
        .name("engine-stdout")
        .start(() -> {
          try (InputStream out = started.getInputStream()) {
            firstLine.complete(readLine(out));
            pumpLines(out);
          } catch (IOException | RuntimeException e) {
            firstLine.completeExceptionally(e);
          }
        });
    String line;
    try {
      line = firstLine.get(properties.handshakeTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      throw new EngineStartException(
          "no handshake within " + properties.handshakeTimeout().toSeconds() + " s", e);
    } catch (ExecutionException e) {
      throw new EngineStartException("handshake could not be read", e.getCause());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EngineStartException("interrupted during the handshake", e);
    }
    if (line == null) {
      throw new EngineStartException("engine exited before the handshake");
    }
    Handshake handshake;
    try {
      handshake = EngineContract.JSON.readValue(line, Handshake.class);
    } catch (JacksonException e) {
      throw new EngineStartException("handshake line breaks the contract");
    }
    if (handshake instanceof HandshakeFailed failed) {
      // The engine's own words reach the status shown to the user: mask them like a log line, so
      // an engine that repeats its token (or a secret) cannot expose it there (T-09).
      throw new EngineStartException(
          "engine reported " + failed.code() + ": " + SensitiveDataMasker.mask(failed.message()));
    }
    HandshakeReady ready = (HandshakeReady) handshake;
    if (ready.port() < 1 || ready.port() > 65535) {
      throw new EngineStartException("handshake has an invalid port");
    }
    if (!supported(ready.contractVersion())) {
      throw new EngineStartException(
          ErrorCode.CONTRACT_MISMATCH
              + ": engine speaks contract "
              + ready.contractVersion()
              + ", this application speaks "
              + EngineContract.SUPPORTED_MAJOR
              + ".x");
    }
    return ready;
  }

  static boolean supported(String contractVersion) {
    if (contractVersion == null || !contractVersion.matches("[0-9]+\\.[0-9]+")) {
      return false;
    }
    return Integer.parseInt(contractVersion.substring(0, contractVersion.indexOf('.')))
        == EngineContract.SUPPORTED_MAJOR;
  }

  /** Reads one line of at most {@value #MAX_HANDSHAKE_LINE} bytes; null at end of stream. */
  static String readLine(InputStream in) throws IOException {
    byte[] buffer = new byte[MAX_HANDSHAKE_LINE];
    int length = 0;
    int next;
    while ((next = in.read()) != -1) {
      if (next == '\n') {
        return new String(buffer, 0, length, StandardCharsets.UTF_8).strip();
      }
      if (length == MAX_HANDSHAKE_LINE) {
        throw new IOException("handshake line too long");
      }
      buffer[length++] = (byte) next;
    }
    return length == 0 ? null : new String(buffer, 0, length, StandardCharsets.UTF_8).strip();
  }

  private static void pump(InputStream stream, String threadName) {
    Thread.ofPlatform()
        .daemon()
        .name(threadName)
        .start(() -> {
          try (stream) {
            pumpLines(stream);
          } catch (IOException ignored) {
            // The process is gone.
          }
        });
  }

  private static void pumpLines(InputStream stream) throws IOException {
    String line;
    while ((line = readLogLine(stream)) != null) {
      engineLog.info("{}", line);
    }
  }

  /** One log line, cut at 8 KiB so that a runaway line cannot exhaust memory. */
  private static String readLogLine(InputStream in) throws IOException {
    byte[] bytes = new byte[8192];
    int length = 0;
    int next;
    while ((next = in.read()) != -1) {
      if (next == '\n') {
        return new String(bytes, 0, length, StandardCharsets.UTF_8).stripTrailing();
      }
      if (length < bytes.length) {
        bytes[length++] = (byte) next;
      }
    }
    return length == 0
        ? null
        : new String(bytes, 0, length, StandardCharsets.UTF_8).stripTrailing();
  }

  private void onExit(Process exited) {
    synchronized (lock) {
      if (stopping || exited != process) {
        return;
      }
      log.warn("Engine exited unexpectedly with code {}", exited.exitValue());
      closeClient();
      process = null;
      if (System.nanoTime() - startedAtNanos > STABLE_UPTIME.toNanos()) {
        restartsDone = 0;
      }
      if (restartsDone >= properties.maxRestarts()) {
        setStatus(
            EngineStatus.of(
                State.FAILED, "engine exited " + (restartsDone + 1) + " times; not restarting"));
        return;
      }
      Duration delay = properties.restartBackoff().multipliedBy(1L << restartsDone);
      restartsDone++;
      setStatus(
          EngineStatus.of(
              State.RESTARTING,
              "restart "
                  + restartsDone
                  + " of "
                  + properties.maxRestarts()
                  + " in "
                  + delay.toMillis()
                  + " ms"));
      restarts.schedule(this::restart, delay.toMillis(), TimeUnit.MILLISECONDS);
    }
  }

  private void restart() {
    synchronized (lock) {
      if (!stopping && status.state() == State.RESTARTING) {
        launch();
      }
    }
  }

  /**
   * Asks the engine to stop, then kills it after the grace period. Idempotent.
   *
   * <p>A start in progress is cut short: its process is killed before the lock is taken, so the
   * handshake ends at once instead of after its timeout. This is what lets Ctrl+C in the CLI and
   * closing the desktop window return quickly while the engine is starting.
   */
  public void stop() {
    Process running;
    EngineClient runningClient;
    OutputStream runningStdin;
    stopsWaiting.incrementAndGet();
    try {
      Process launching = starting;
      if (launching != null) {
        kill(launching);
      }
      synchronized (lock) {
        stopping = true;
        running = process;
        runningClient = client;
        runningStdin = stdin;
        process = null;
        client = null;
        stdin = null;
      }
    } finally {
      stopsWaiting.decrementAndGet();
    }
    if (running != null) {
      if (runningClient != null) {
        try {
          runningClient.shutdown();
        } catch (RuntimeException e) {
          log.debug("Engine shutdown request failed: {}", e.getMessage());
        }
        runningClient.close();
      }
      closeQuietly(runningStdin);
      awaitOrKill(running, properties.shutdownGrace());
    }
    synchronized (lock) {
      if (status.state() != State.NOT_CONFIGURED) {
        setStatus(EngineStatus.of(State.STOPPED, null));
      }
    }
  }

  private static void closeQuietly(OutputStream current) {
    if (current != null) {
      try {
        current.close();
      } catch (IOException ignored) {
        // Closing is best effort; EOF is what matters.
      }
    }
  }

  private static void awaitOrKill(Process running, Duration grace) {
    try {
      if (running.waitFor(grace.toMillis(), TimeUnit.MILLISECONDS)) {
        return;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    log.warn("Engine did not exit within {} s; killing it", grace.toSeconds());
    kill(running);
  }

  private static void kill(Process running) {
    running.descendants().forEach(ProcessHandle::destroyForcibly);
    running.destroyForcibly();
    try {
      running.waitFor(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void closeClient() {
    if (client != null) {
      client.close();
      client = null;
    }
  }

  private void setStatus(EngineStatus next) {
    status = next;
    try {
      notifications.execute(() -> {
        for (Consumer<EngineStatus> listener : listeners) {
          try {
            listener.accept(next);
          } catch (RuntimeException e) {
            log.warn("Engine status listener failed", e);
          }
        }
      });
    } catch (RejectedExecutionException e) {
      // Closed: nobody is listening any more.
    }
  }

  @Override
  public void close() {
    stop();
    restarts.shutdownNow();
    notifications.shutdown();
    try {
      notifications.awaitTermination(2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** The engine could not be started; the message never contains the token. */
  static final class EngineStartException extends RuntimeException {
    EngineStartException(String message) {
      super(message);
    }

    EngineStartException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
