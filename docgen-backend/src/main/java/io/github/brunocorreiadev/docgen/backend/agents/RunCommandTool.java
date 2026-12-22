package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Runs a command the user declared (ADR 0015). The argument is only its name: anything else, even a
 * name with something after it, is refused, so a model never chooses what runs nor with what
 * (T-39).
 *
 * <p>Not a bean like the other tools: it is made for each step, with the commands the project
 * allows at that moment.
 */
final class RunCommandTool implements AgentTool {

  static final String NAME = "run_command";

  /** Runs one command for the step, or throws {@link AgentPause} to ask the user first. */
  interface Runner {
    ToolResult run(CommandInfo command, int maxTokens);
  }

  private final Map<String, CommandInfo> commands = new LinkedHashMap<>();
  private final Runner runner;

  RunCommandTool(List<CommandInfo> allowed, Runner runner) {
    allowed.forEach(command -> commands.put(command.name(), command));
    this.runner = runner;
  }

  @Override
  public String name() {
    return NAME;
  }

  /** At most 484 characters for ten commands with the longest names; the contract allows 500. */
  @Override
  public String description() {
    return "Runs a command the user allowed. Argument: only its name, one of: "
        + commands.keySet().stream().collect(Collectors.joining(", "));
  }

  @Override
  public AgentCapability capability() {
    return AgentCapability.RUN_COMMANDS;
  }

  @Override
  public ToolResult run(ToolContext context, String argument) {
    CommandInfo command = commands.get(argument.strip());
    if (command == null) {
      throw new ToolFailure(
          "the argument is only the name of a command, one of: "
              + String.join(", ", commands.keySet()));
    }
    return runner.run(command, context.maxTokens());
  }
}
