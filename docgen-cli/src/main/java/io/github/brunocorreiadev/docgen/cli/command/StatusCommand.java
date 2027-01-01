package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.util.Optional;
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
    Gateway gateway = context.gateway();
    Optional<String> server = gateway.server();
    if (server.isEmpty()) {
      // In this process the engine starts only when asked; a server manages its own engine, and
      // its report says where it stands.
      SystemCheck.startEngine(context);
    }
    StatusView status = gateway.status();
    Output output = context.output();
    if (output.json()) {
      output.json(status);
    } else {
      SystemCheck.printOverall(output, "DocGen", status);
      output.line();
      SystemCheck.printComponents(output, status);
      if (server.isPresent()) {
        SystemCheck.explainServerEngine(output, status);
      }
      output.line();
      output.field("Projects", Long.toString(status.projects()));
      output.field("Active tasks", Long.toString(status.activeTasks()));
      server.ifPresent(url -> output.field("Server", url));
      output.field("Data", context.dataDirectory().toString());
    }
    return SystemCheck.exitCode(status);
  }
}
