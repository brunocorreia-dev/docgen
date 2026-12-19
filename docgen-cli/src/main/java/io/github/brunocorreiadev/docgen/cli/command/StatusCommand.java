package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.backend.system.SystemStatus;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.view.StatusView;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/**
 * {@code docgen status}: whether DocGen can work right now, component by component.
 *
 * <p>Exits with 0 when the report says UP or DEGRADED (DocGen works, perhaps without the model) and
 * with 5 when it says DOWN, so {@code docgen status && ...} reads naturally in a script.
 */
@Command(
    name = "status",
    description = {
      "Check the database, the key vault, the engine, the model provider and the memory.",
      "Starts the engine for the check when one is configured."
    })
public final class StatusCommand implements Callable<Integer> {

  private final CliContext context;

  StatusCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    SystemStatus status = SystemCheck.run(context.core());
    Output output = context.output();
    if (output.json()) {
      output.json(StatusView.of(status));
    } else {
      SystemCheck.printOverall(output, "DocGen", status);
      output.line();
      SystemCheck.printComponents(output, status);
      output.line();
      output.field("Projects", Long.toString(status.projects()));
      output.field("Active tasks", Long.toString(status.activeTasks()));
      output.field("Data", context.core().dataDirectory().root().toString());
    }
    return SystemCheck.exitCode(status);
  }
}
