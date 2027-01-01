package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatusService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.AgentHints;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.List;

/** The health check shared by {@code docgen init} and {@code docgen status}. */
final class SystemCheck {

  private SystemCheck() {}

  /**
   * Starts the engine when one is configured, then asks the Core for its status.
   *
   * <p>{@link SystemStatusService} is passive on purpose (it never starts anything), and in CLI
   * mode the engine does not start on its own. Without this step the model provider would always
   * read "not checked".
   */
  static StatusView run(CliContext context) {
    startEngine(context);
    return StatusView.of(context.core().service(SystemStatusService.class).status());
  }

  /**
   * Starts the engine when one is configured and returns its state once the start is over.
   *
   * <p>Starting blocks until the engine answers or fails, within the handshake timeout of its
   * configuration; the engine stops again when the command ends. Ctrl+C meanwhile stops the engine,
   * which ends the start at once, and the command then ends as cancelled.
   */
  static EngineStatus startEngine(CliContext context) {
    EngineProcessManager engine = context.core().service(EngineProcessManager.class);
    if (engine.status().state() != EngineStatus.State.NOT_CONFIGURED) {
      context.output().notice("Starting the engine...");
      try (CliContext.Registration stop = context.onInterrupt(engine::stop)) {
        engine.start();
      }
      context.checkInterrupted();
    }
    return engine.status();
  }

  /**
   * Starts the engine for a command that cannot work without it.
   *
   * @throws CliException with {@link ExitCodes#UNAVAILABLE} when no engine is configured or it did
   *     not start
   */
  static void requireEngine(CliContext context) {
    EngineStatus status = startEngine(context);
    switch (status.state()) {
      case AVAILABLE -> {
        // Ready.
      }
      case NOT_CONFIGURED ->
          throw new CliException(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "No DocGen engine is configured: " + status.detail() + ".",
              "Install DocGen with its engine, or point DOCGEN_ENGINE_COMMAND at a docgen-ai"
                  + " build. 'docgen doctor' shows what works without it.");
      default ->
          throw new CliException(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "The DocGen engine did not start"
                  + (status.detail() == null ? "." : ": " + status.detail()),
              AgentHints.DOCTOR);
    }
  }

  /** {@code DOWN} means the Core cannot work: scripts see it as a dependency failure. */
  static int exitCode(StatusView status) {
    return status.overall().equals(SystemStatus.Overall.DOWN.name())
        ? ExitCodes.UNAVAILABLE
        : ExitCodes.OK;
  }

  /**
   * The components as a table. Cells stay plain: {@link Output#table} makes every cell safe, which
   * would turn color sequences into replacement characters; the overall line carries the color.
   */
  static void printComponents(Output output, StatusView status) {
    List<List<String>> rows =
        status.components().stream()
            .map(c -> List.of(c.name(), c.state(), c.detail() == null ? "" : c.detail()))
            .toList();
    output.table(List.of("COMPONENT", "STATE", "DETAIL"), rows);
  }

  /**
   * What {@link #printComponents} leaves out of a server's report: its engine rests until a command
   * needs it, and Ollama is asked through the engine. Without this line the report of a server that
   * has just started reads as a failure.
   */
  static void explainServerEngine(Output output, StatusView status) {
    if (status.components().stream()
        .anyMatch(c -> c.name().equals("engine") && c.state().equals("DOWN"))) {
      output.line("The local server starts the engine when a command needs it.");
    }
  }

  /** One line with the overall state, colored as a whole (text is made safe before styling). */
  static void printOverall(Output output, String label, StatusView status) {
    Style style =
        switch (status.overall()) {
          case "UP" -> Style.GREEN;
          case "DEGRADED" -> Style.YELLOW;
          default -> Style.RED;
        };
    output.line(style, label + ": " + status.overall());
  }
}
