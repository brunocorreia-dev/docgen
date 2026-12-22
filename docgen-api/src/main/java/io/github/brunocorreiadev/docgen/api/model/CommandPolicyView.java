package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandPolicy;
import java.util.List;

/** The {@code CommandPolicy} schema: what a project lets DocGen run. */
public record CommandPolicyView(boolean enabled, List<CommandView> commands) {

  /** The {@code Command} schema. */
  public record CommandView(
      String name,
      List<String> line,
      long timeoutSeconds,
      boolean verification,
      boolean preapproved,
      String updatedAt) {

    public static CommandView of(CommandInfo command) {
      return new CommandView(
          command.name(),
          command.line(),
          command.timeout().toSeconds(),
          command.verification(),
          command.preapproved(),
          command.updatedAt().toString());
    }
  }

  public static CommandPolicyView of(CommandPolicy policy) {
    return new CommandPolicyView(
        policy.enabled(), policy.commands().stream().map(CommandView::of).toList());
  }
}
