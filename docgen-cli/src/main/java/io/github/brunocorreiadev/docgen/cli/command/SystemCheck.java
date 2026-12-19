package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatusService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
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
  static SystemStatus run(CliContext context) {
    startEngine(context);
    return context.core().service(SystemStatusService.class).status();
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

  /** {@code DOWN} means the Core cannot work: scripts see it as a dependency failure. */
  static int exitCode(SystemStatus status) {
    return status.overall() == SystemStatus.Overall.DOWN ? ExitCodes.UNAVAILABLE : ExitCodes.OK;
  }

  /**
   * The components as a table. Cells stay plain: {@link Output#table} makes every cell safe, which
   * would turn color sequences into replacement characters; the overall line carries the color.
   */
  static void printComponents(Output output, SystemStatus status) {
    List<List<String>> rows =
        status.components().stream()
            .map(c ->
                List.of(c.component().id(), c.state().name(), c.detail() == null ? "" : c.detail()))
            .toList();
    output.table(List.of("COMPONENT", "STATE", "DETAIL"), rows);
  }

  /** One line with the overall state, colored as a whole (text is made safe before styling). */
  static void printOverall(Output output, String label, SystemStatus status) {
    Style style =
        switch (status.overall()) {
          case UP -> Style.GREEN;
          case DEGRADED -> Style.YELLOW;
          case DOWN -> Style.RED;
        };
    output.line(style, label + ": " + status.overall().name());
  }
}
