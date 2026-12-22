package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.AgentView;
import io.github.brunocorreiadev.docgen.api.model.TaskView;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/**
 * {@code docgen agent}: who works on the tasks and what each one may do. Agents take no orders
 * here; they work on tasks, which {@code docgen plan} creates.
 */
@Command(
    name = "agent",
    description = "List the agents and see what they are working on.",
    subcommands = {AgentCommand.ListAgents.class, AgentCommand.Status.class})
public final class AgentCommand implements Callable<Integer> {

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** {@code docgen agent list}: what each agent is for and what it may do. */
  @Command(name = "list", description = "List the agents, what they do and what they may use.")
  static final class ListAgents implements Callable<Integer> {

    private final CliContext context;

    ListAgents(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      List<AgentView> agents = context.gateway().agents();
      Output output = context.output();
      if (output.json()) {
        output.json(agents);
        return ExitCodes.OK;
      }
      output.table(
          List.of("ID", "CAPABILITIES", "DESCRIPTION"),
          agents.stream()
              .map(a -> List.of(a.id(), String.join(", ", a.capabilities()), a.description()))
              .toList());
      return ExitCodes.OK;
    }
  }

  /** {@code docgen agent status}: the task each agent is on. */
  @Command(
      name = "status",
      description = {
        "Show the task each agent is working on.",
        "Without 'docgen serve' the agents only work inside the command that waits for them."
      })
  static final class Status implements Callable<Integer> {

    private static final int REQUEST_COLUMN = 60;

    private final CliContext context;

    Status(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      Gateway gateway = context.gateway();
      List<AgentView> agents = gateway.agents();
      Output output = context.output();
      if (output.json()) {
        output.json(agents);
        return ExitCodes.OK;
      }
      List<List<String>> rows = new ArrayList<>();
      for (AgentView agent : agents) {
        if (agent.currentTaskId() == null) {
          rows.add(List.of(agent.id(), agent.status(), "", ""));
        } else {
          TaskView task = gateway.task(UUID.fromString(agent.currentTaskId()));
          rows.add(
              List.of(
                  agent.id(),
                  agent.status(),
                  Formats.shortId(task.id()),
                  TaskFormats.firstLine(task.request(), REQUEST_COLUMN)));
        }
      }
      output.table(List.of("ID", "STATUS", "TASK", "REQUEST"), rows);
      return ExitCodes.OK;
    }
  }
}
