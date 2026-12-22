package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.List;
import java.util.Optional;

/**
 * What a project lets DocGen run.
 *
 * @param enabled whether anything may run at all; off until the user turns it on
 * @param commands every declared command, by name
 */
public record CommandPolicy(boolean enabled, List<CommandInfo> commands) {

  public CommandPolicy {
    commands = List.copyOf(commands);
  }

  /** The commands that may run now: none while the project has them off. */
  public List<CommandInfo> allowed() {
    return enabled ? commands : List.of();
  }

  /** The allowed command with exactly this name. */
  public Optional<CommandInfo> allowed(String name) {
    return allowed().stream().filter(command -> command.name().equals(name)).findFirst();
  }
}
