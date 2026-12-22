package io.github.brunocorreiadev.docgen.backend.commands;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandException.Reason;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The commands a project lets DocGen run (ADR 0015). The user declares them and turns them on;
 * nothing here is reachable by an agent, which can only name one.
 */
@Service
public class CommandService {

  public static final int MAX_COMMANDS = 10;
  public static final int MAX_ARGUMENTS = 50;
  public static final int MAX_ARGUMENT_LENGTH = 1000;
  public static final int MAX_TIMEOUT_SECONDS = 3600;

  private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,39}");

  private final ProjectCommandRepository commands;
  private final ProjectCommandPolicyRepository policies;
  private final ProjectService projects;
  private final AuditService audit;
  private final Clock clock;

  CommandService(
      ProjectCommandRepository commands,
      ProjectCommandPolicyRepository policies,
      ProjectService projects,
      AuditService audit,
      Clock clock) {
    this.commands = commands;
    this.policies = policies;
    this.projects = projects;
    this.audit = audit;
    this.clock = clock;
  }

  /** Lower-case letters, digits and {@code -}, starting with a letter. */
  public static boolean isValidName(String name) {
    return name != null && NAME.matcher(name).matches();
  }

  @Transactional(readOnly = true)
  public CommandPolicy policy(UUID projectId) {
    projects.open(projectId);
    return new CommandPolicy(
        policies.findById(projectId).map(ProjectCommandPolicy::enabled).orElse(false),
        commands.findByProjectIdOrderByNameAsc(projectId).stream()
            .map(ProjectCommand::toInfo)
            .toList());
  }

  /** Declares a command, or replaces the one with the same name. */
  @Transactional
  public CommandInfo declare(UUID projectId, CommandDraft draft) {
    projects.open(projectId);
    requireValid(draft);
    ProjectCommand command = commands.findByProjectIdAndName(projectId, draft.name()).orElse(null);
    if (command == null) {
      if (commands.countByProjectId(projectId) >= MAX_COMMANDS) {
        throw new CommandException(
            Reason.TOO_MANY_COMMANDS, "a project has at most " + MAX_COMMANDS + " commands");
      }
      command = commands.save(new ProjectCommand(projectId, draft, clock.instant()));
    } else {
      command.update(draft, clock.instant());
    }
    // The line itself stays in its row; its hash is enough to tell which one was declared.
    audit.record(
        Actor.USER,
        "COMMAND_DECLARED",
        projectId,
        null,
        Map.of(
            "name",
            draft.name(),
            "sha256",
            AuthorizedWriter.sha256(String.join("\0", draft.line())),
            "verification",
            draft.verification(),
            "preapproved",
            draft.preapproved()));
    return command.toInfo();
  }

  @Transactional
  public void remove(UUID projectId, String name) {
    projects.open(projectId);
    ProjectCommand command =
        commands
            .findByProjectIdAndName(projectId, name)
            .orElseThrow(() ->
                new CommandException(
                    Reason.COMMAND_NOT_FOUND, "the project has no command with this name"));
    commands.delete(command);
    audit.record(Actor.USER, "COMMAND_REMOVED", projectId, null, Map.of("name", name));
  }

  /** Lets the project's commands run, or stops them all without losing the declarations. */
  @Transactional
  public CommandPolicy setEnabled(UUID projectId, boolean enabled) {
    projects.open(projectId);
    policies
        .findById(projectId)
        .ifPresentOrElse(
            policy -> policy.set(enabled, clock.instant()),
            () -> policies.save(new ProjectCommandPolicy(projectId, enabled, clock.instant())));
    audit.record(
        Actor.USER, enabled ? "COMMANDS_ENABLED" : "COMMANDS_DISABLED", projectId, null, Map.of());
    return policy(projectId);
  }

  private static void requireValid(CommandDraft draft) {
    if (!isValidName(draft.name())) {
      throw invalid(
          "a name has lower-case letters, digits and '-', starts with a letter and has at most "
              + ProjectCommand.MAX_NAME_LENGTH
              + " characters");
    }
    List<String> line = draft.line();
    if (line.isEmpty() || line.getFirst().isBlank()) {
      throw invalid("the program to run is missing");
    }
    if (line.size() > MAX_ARGUMENTS) {
      throw invalid("more than " + MAX_ARGUMENTS + " arguments");
    }
    for (String argument : line) {
      if (argument.length() > MAX_ARGUMENT_LENGTH) {
        throw invalid("an argument is longer than " + MAX_ARGUMENT_LENGTH);
      }
      // What the user approves later is this text: nothing in it may be invisible.
      if (!TaskText.clean(argument, MAX_ARGUMENT_LENGTH).equals(argument)
          || argument.indexOf('\n') >= 0
          || argument.indexOf('\r') >= 0) {
        throw invalid("an argument has a line break or a control character");
      }
      if (SecretRedactor.redact(argument).count() > 0) {
        throw invalid(
            "an argument looks like a secret, and the command is stored and shown; let the program"
                + " read it from its own configuration");
      }
    }
    if (draft.timeoutSeconds() < 1 || draft.timeoutSeconds() > MAX_TIMEOUT_SECONDS) {
      throw invalid("the timeout is 1 to " + MAX_TIMEOUT_SECONDS + " seconds");
    }
  }

  private static CommandException invalid(String why) {
    return new CommandException(Reason.INVALID_COMMAND, why);
  }
}
