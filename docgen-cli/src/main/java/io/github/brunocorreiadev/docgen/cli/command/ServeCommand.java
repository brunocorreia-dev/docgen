package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.server.ServerDiscovery;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.ServerCore;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.view.ServerView;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
 */
@Command(
    name = "serve",
    description = {
      "Run the local DocGen server: the REST API on 127.0.0.1, for the GUI.",
      "While it runs, the project, task, plan and status commands of the same data directory send"
          + " their work to it.",
      "Stop it with Ctrl+C."
    })
public final class ServeCommand implements Callable<Integer> {

  /** How often the wait checks that the server still runs. */
  private static final long CHECK_SECONDS = 1;

  private final CliContext context;

  @Option(
      names = "--port",
      paramLabel = "PORT",
      defaultValue = "" + RuntimeMode.DEFAULT_PORT,
      description = "TCP port on 127.0.0.1 (default: ${DEFAULT-VALUE}; 0 lets the system choose).")
  int port;

  ServeCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() throws InterruptedException {
    if (port < 0 || port > 65535) {
      throw new CliException(
          ExitCodes.USAGE,
          "VALIDATION_FAILED",
          "Invalid port " + port + ": use a number from 0 to 65535.",
          "Run 'docgen serve --help' for the usage.");
    }
    context.interruptNotice("Stopping the server...");
    ServerCore server = (ServerCore) context.core(directory -> ServerCore.start(directory, port));
    CountDownLatch stop = new CountDownLatch(1);
    try (CliContext.Registration onCtrlC = context.onInterrupt(stop::countDown)) {
      printReady(server);
      while (!stop.await(CHECK_SECONDS, TimeUnit.SECONDS)) {
        if (!server.isRunning()) {
          throw new CliException(
              ExitCodes.FAILURE,
              "INTERNAL_ERROR",
              "The server stopped unexpectedly.",
              "Details are in the log file: " + server.dataDirectory().logFile());
        }
      }
    }
    server.close();
    context.output().notice("Server stopped.");
    return ExitCodes.INTERRUPTED;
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
    output.line("Press Ctrl+C to stop it.");
  }
}
