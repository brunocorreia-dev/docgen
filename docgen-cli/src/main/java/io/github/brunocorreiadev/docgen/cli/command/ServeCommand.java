package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.SingleInstanceLock;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskQuery;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.core.RemoteGateway;
import io.github.brunocorreiadev.docgen.cli.core.ServerCore;
import io.github.brunocorreiadev.docgen.cli.core.ServerLocator;
import io.github.brunocorreiadev.docgen.cli.core.StopRequest;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.view.ServerView;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code docgen serve}: runs the local server until Ctrl+C (ADR 0013, item 2).
 *
 * <p>The server holds the data directory and publishes the discovery file, through which clients
 * find it and its token.
 *
 * <p>Ctrl+C is the normal way to stop it. The shutdown hook of {@code DocGenCli} releases the wait
 * below, the command closes the server (discovery file first, then the API, then the lock) and the
 * process ends with 130, the shell's code for an interrupted program.
 *
 * <p>{@code docgen serve --stop} asks for the same from another terminal, through a {@link
 * StopRequest}. The server then ends with 0: it was told to, by its own user.
 */
@Command(
    name = "serve",
    description = {
      "Run the local DocGen server: the REST API on 127.0.0.1, for the GUI.",
      "While it runs, the project, task, plan and status commands of the same data directory send"
          + " their work to it.",
      "Stop it with Ctrl+C, or with 'docgen serve --stop' from another terminal."
    })
public final class ServeCommand implements Callable<Integer> {

  /** How often the wait checks that the server still runs. */
  private static final long CHECK_SECONDS = 1;

  /** How long {@code --stop} waits: a server ends its requests and streams first. */
  private static final long STOP_SECONDS = 30;

  private static final Logger log = LoggerFactory.getLogger(ServeCommand.class);

  private final CliContext context;

  @Option(
      names = "--port",
      paramLabel = "PORT",
      defaultValue = "" + RuntimeMode.DEFAULT_PORT,
      description = "TCP port on 127.0.0.1 (default: ${DEFAULT-VALUE}; 0 lets the system choose).")
  int port;

  @Option(
      names = "--stop",
      description =
          "Stop the server of this data directory, as Ctrl+C in its terminal would. It asks first"
              + " when a task is running there.")
  boolean stop;

  /**
   * What {@code --stop} did, as JSON.
   *
   * @param stopped false when no server was running
   */
  record StopView(boolean stopped, String url, Long pid) {}

  ServeCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() throws InterruptedException {
    return stop ? stop() : serve();
  }

  private int serve() throws InterruptedException {
    if (port < 0 || port > 65535) {
      throw new CliException(
          ExitCodes.USAGE,
          "VALIDATION_FAILED",
          "Invalid port " + port + ": use a number from 0 to 65535.",
          "Run 'docgen serve --help' for the usage.");
    }
    context.interruptNotice("Stopping the server...");
    ServerCore server = (ServerCore) context.core(directory -> ServerCore.start(directory, port));
    Optional<ServerDiscovery> discovery = server.discovery();
    boolean asked = false;
    CountDownLatch interrupted = new CountDownLatch(1);
    try (CliContext.Registration onCtrlC = context.onInterrupt(interrupted::countDown)) {
      printReady(server);
      while (!asked && !interrupted.await(CHECK_SECONDS, TimeUnit.SECONDS)) {
        asked =
            discovery.isPresent() && StopRequest.isLeft(server.dataDirectory(), discovery.get());
        if (!server.isRunning()) {
          throw new CliException(
              ExitCodes.FAILURE,
              "INTERNAL_ERROR",
              "The server stopped unexpectedly.",
              "Details are in the log file: " + server.dataDirectory().logFile());
        }
      }
    }
    forget(server.dataDirectory());
    server.close();
    context.output().notice("Server stopped.");
    return asked ? ExitCodes.OK : ExitCodes.INTERRUPTED;
  }

  /** While this process still holds the lock, so the request cannot be one for the next server. */
  private static void forget(DataDirectory data) {
    try {
      StopRequest.clear(data);
    } catch (IOException e) {
      // Harmless: it names this run, and no other server obeys it.
      log.warn("Could not remove the request to stop: {}", e.toString());
    }
  }

  private int stop() throws InterruptedException {
    Path root = context.dataDirectory();
    Optional<ServerDiscovery> found = ServerLocator.alive(root);
    if (found.isEmpty()) {
      print(new StopView(false, null, null), "No DocGen server is running on " + root + ".");
      return ExitCodes.OK;
    }
    ServerDiscovery server = found.get();
    // Its answer, with the token of the file, is what proves that the process is that server.
    try (RemoteGateway gateway =
        ServerLocator.connect(root).orElseThrow(() -> doesNotAnswer(server))) {
      int working = working(gateway);
      if (working > 0
          && !context.confirm(
              Formats.count(working, "task")
                  + " running there will stop, to go on later with 'docgen task resume'. Stop the"
                  + " server?")) {
        throw new CliException(
            ExitCodes.APPROVAL_REQUIRED, "APPROVAL_REQUIRED", "The server goes on running.", null);
      }
    }
    DataDirectory data;
    try {
      data = DataDirectory.ensureCreated(root);
      StopRequest.leave(data, server);
    } catch (IOException e) {
      throw new CliException(
          ExitCodes.UNAVAILABLE,
          "DEPENDENCY_UNAVAILABLE",
          "The data directory cannot be used: " + root + " (" + e.getMessage() + ")",
          "Stop the server with Ctrl+C in its terminal.");
    }
    awaitEnd(data, server);
    print(
        new StopView(true, server.baseUrl(), server.pid()),
        "Stopped the server at " + server.baseUrl() + " (PID " + server.pid() + ").");
    return ExitCodes.OK;
  }

  private static int working(Gateway gateway) {
    return gateway
        .tasks(
            new Gateway.TaskFilter(
                null, TaskState.workingStates(), true, true, TaskQuery.MAX_LIMIT, null))
        .items()
        .size();
  }

  /** Until the data directory is free, so that the next command can open it. */
  private void awaitEnd(DataDirectory data, ServerDiscovery server) throws InterruptedException {
    CountDownLatch interrupted = new CountDownLatch(1);
    try (CliContext.Registration onCtrlC = context.onInterrupt(interrupted::countDown)) {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(STOP_SECONDS);
      while (!isFree(data)) {
        if (interrupted.await(200, TimeUnit.MILLISECONDS)) {
          throw new CliException(
              ExitCodes.INTERRUPTED,
              "CANCELLED",
              "The server was already asked to stop, and is stopping.",
              null);
        }
        if (System.nanoTime() > deadline) {
          throw new CliException(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "The server at "
                  + server.baseUrl()
                  + " (PID "
                  + server.pid()
                  + ") was asked to stop and is still running after "
                  + STOP_SECONDS
                  + " seconds.",
              "Look at its terminal; Ctrl+C there stops it too.");
        }
      }
    }
  }

  private static boolean isFree(DataDirectory data) {
    try (SingleInstanceLock lock = SingleInstanceLock.tryAcquire(data.lockFile()).orElse(null)) {
      return lock != null;
    } catch (IOException e) {
      return false;
    }
  }

  private static CliException doesNotAnswer(ServerDiscovery server) {
    return new CliException(
        ExitCodes.UNAVAILABLE,
        "DEPENDENCY_UNAVAILABLE",
        "The server at "
            + server.baseUrl()
            + " (PID "
            + server.pid()
            + ") does not answer, so nothing proves that this process is DocGen. Nothing was"
            + " stopped.",
        "If its terminal is open, press Ctrl+C there.");
  }

  private void print(StopView view, String text) {
    Output output = context.output();
    if (output.json()) {
      output.json(view);
    } else {
      output.line(text);
    }
  }

  private void printReady(ServerCore server) {
    String url = server.discovery().map(ServerDiscovery::baseUrl).orElse("port " + server.port());
    Output output = context.output();
    if (output.json()) {
      output.jsonLine(
          new ServerView(
              url,
              server.port(),
              ProcessHandle.current().pid(),
              server.dataDirectory().root().toString(),
              ApiVersion.info().application(),
              ApiVersion.CONTRACT));
      return;
    }
    output.line(Output.Style.BOLD, "DocGen server running at " + url);
    output.field("API", url + "/api/v1 (contract " + ApiVersion.CONTRACT + ")");
    output.field("PID", Long.toString(ProcessHandle.current().pid()));
    output.field("Data", server.dataDirectory().root().toString());
    output.field("Log", server.dataDirectory().logFile().toString());
    output.line();
    output.line("Other docgen commands on this data directory now send their work to this server.");
    output.line("Press Ctrl+C to stop it, or run 'docgen serve --stop' in another terminal.");
  }
}
