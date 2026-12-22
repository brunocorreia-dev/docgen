package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.CommandDeclaration;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyView;
import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandText;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code docgen project command}: what a project lets DocGen run (ADR 0015). The agents choose one
 * by its name and can change nothing in it. Only the CLI declares commands; the GUI shows them.
 */
@Command(
    name = "command",
    description = "Declare the commands DocGen may run in a project, such as its tests.",
    subcommands = {
      ProjectCommandsCommand.ListCommands.class,
      ProjectCommandsCommand.Add.class,
      ProjectCommandsCommand.Remove.class,
      ProjectCommandsCommand.Enable.class,
      ProjectCommandsCommand.Disable.class
    })
final class ProjectCommandsCommand implements Callable<Integer> {

  /** Said where a command is declared or turned on: the risk the user accepts (D-48). */
  private static final String NO_SANDBOX =
      "a command runs with your own permissions, and DocGen is not a sandbox. Tests run the code of"
          + " the project, including what the agents wrote and you approved.";

  @Spec CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** The project every subcommand works on. */
  static final class Target {

    @Option(
        names = "--project",
        paramLabel = "<project>",
        description =
            "Id, start of the id, name or directory of the project (default: the project of the"
                + " current directory).")
    String project;

    UUID id(CliContext context) {
      ProjectView found =
          new ProjectResolver(context.gateway(), context.workingDirectory()).resolve(project);
      return UUID.fromString(found.id());
    }
  }

  /** {@code docgen project command list}. */
  @Command(name = "list", description = "List the commands of a project.")
  static final class ListCommands implements Callable<Integer> {

    @Mixin Target target;

    private final CliContext context;

    ListCommands(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      CommandPolicyView policy = context.gateway().commands(target.id(context));
      Output output = context.output();
      if (output.json()) {
        output.json(policy);
        return ExitCodes.OK;
      }
      if (policy.commands().isEmpty()) {
        output.line("No commands: DocGen runs nothing in this project.");
        output.line("Declare one with: docgen project command add <name> -- <program> [<args>]");
        return ExitCodes.OK;
      }
      output.table(
          List.of("NAME", "TIME LIMIT", "WHEN", "ASKS", "RUNS"),
          policy.commands().stream()
              .map(command ->
                  List.of(
                      command.name(),
                      OperationFormats.duration(Duration.ofSeconds(command.timeoutSeconds())),
                      command.verification() ? "on request, at the end" : "on request",
                      command.preapproved() ? "no" : "every time",
                      CommandText.of(command.line())))
              .toList());
      output.line();
      state(output, policy.enabled());
      return ExitCodes.OK;
    }
  }

  /** {@code docgen project command add <name> [options] -- <program> [<argument>...]}. */
  @Command(
      name = "add",
      description = {
        "Declare a command, or replace the one with the same name.",
        "Everything after '--' is the program and its arguments, run as they are in the project's"
            + " directory: there is no shell, so pipes, '&&', '*' and variables do not work.",
        "Example: docgen project command add test --verify -- ./mvnw -q test"
      })
  static final class Add implements Callable<Integer> {

    @Spec CommandSpec spec;

    @Mixin Target target;

    @Parameters(
        index = "0",
        paramLabel = "<name>",
        description = "Name the agents use: lower-case letters, digits and '-'.")
    String name;

    @Parameters(
        index = "1..*",
        arity = "0..*",
        paramLabel = "-- <program> <argument>",
        description = "The program and its arguments.")
    List<String> line = List.of();

    @Option(
        names = "--timeout",
        paramLabel = "<seconds>",
        defaultValue = "" + CommandDraft.DEFAULT_TIMEOUT_SECONDS,
        description =
            "Stop it after this long, 1 to "
                + CommandService.MAX_TIMEOUT_SECONDS
                + " (default: ${DEFAULT-VALUE}).")
    int timeout;

    @Option(
        names = "--verify",
        description = "Also run it after the last step of a plan; if it fails, so does the task.")
    boolean verification;

    @Option(names = "--preapproved", description = "Run it without asking each time.")
    boolean preapproved;

    private final CliContext context;

    Add(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      check();
      UUID project = target.id(context);
      CommandPolicyView.CommandView declared =
          context
              .gateway()
              .declareCommand(
                  project, name, new CommandDeclaration(line, timeout, verification, preapproved));
      Output output = context.output();
      if (output.json()) {
        output.json(declared);
        return ExitCodes.OK;
      }
      output.line(Style.GREEN, "Declared the command " + declared.name());
      output.field("Runs", CommandText.of(declared.line()));
      output.field(
          "Time limit", OperationFormats.duration(Duration.ofSeconds(declared.timeoutSeconds())));
      output.field(
          "When",
          declared.verification()
              ? "when the agents ask for it, and after the last step of a plan"
              : "when the agents ask for it");
      output.field("Asks", declared.preapproved() ? "no: it is pre-approved" : "every time");
      output.warn(NO_SANDBOX);
      output.line();
      state(output, context.gateway().commands(project).enabled());
      return ExitCodes.OK;
    }

    /** What the Core and the API refuse too, each with words about its own fields. */
    private void check() {
      requireName(name);
      // Without '--' an option of the program that DocGen also has, such as --debug, would be taken
      // by DocGen and silently missing from the declared command.
      if (!spec.root().commandLine().getParseResult().originalArgs().contains("--")) {
        throw CliException.usage(
            "Put '--' before the program to run.",
            "For example: docgen project command add " + name + " -- ./mvnw -q test");
      }
      if (line.isEmpty()) {
        throw CliException.usage("The program to run is missing after '--'.", null);
      }
      if (line.size() > CommandService.MAX_ARGUMENTS) {
        throw CliException.usage(
            "The command has more than " + CommandService.MAX_ARGUMENTS + " parts.",
            "Put it in a script of the project and declare the script.");
      }
      if (line.stream().anyMatch(part -> part.length() > CommandService.MAX_ARGUMENT_LENGTH)) {
        throw CliException.usage(
            "An argument is longer than " + CommandService.MAX_ARGUMENT_LENGTH + " characters.",
            "Put it in a script of the project and declare the script.");
      }
      if (timeout < 1 || timeout > CommandService.MAX_TIMEOUT_SECONDS) {
        throw CliException.usage(
            "--timeout must be between 1 and " + CommandService.MAX_TIMEOUT_SECONDS + ".", null);
      }
    }
  }

  /** {@code docgen project command remove <name>}. */
  @Command(name = "remove", description = "Remove a command of a project.")
  static final class Remove implements Callable<Integer> {

    @Mixin Target target;

    @Parameters(paramLabel = "<name>", description = "Name of the command.")
    String name;

    private final CliContext context;

    Remove(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      requireName(name);
      UUID project = target.id(context);
      context.gateway().removeCommand(project, name);
      Output output = context.output();
      if (output.json()) {
        output.json(context.gateway().commands(project));
      } else {
        output.line(Style.GREEN, "Removed the command " + name + ".");
      }
      return ExitCodes.OK;
    }
  }

  /** {@code docgen project command enable}. */
  @Command(name = "enable", description = "Let DocGen run the declared commands of a project.")
  static final class Enable implements Callable<Integer> {

    @Mixin Target target;

    private final CliContext context;

    Enable(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      return turn(context, target.id(context), true);
    }
  }

  /** {@code docgen project command disable}. */
  @Command(
      name = "disable",
      description = "Stop DocGen from running any command of a project; the declarations stay.")
  static final class Disable implements Callable<Integer> {

    @Mixin Target target;

    private final CliContext context;

    Disable(CliContext context) {
      this.context = context;
    }

    @Override
    public Integer call() {
      return turn(context, target.id(context), false);
    }
  }

  private static int turn(CliContext context, UUID project, boolean enabled) {
    CommandPolicyView policy = context.gateway().enableCommands(project, enabled);
    Output output = context.output();
    if (output.json()) {
      output.json(policy);
      return ExitCodes.OK;
    }
    if (enabled) {
      output.warn(NO_SANDBOX);
    }
    state(output, policy.enabled());
    return ExitCodes.OK;
  }

  private static void state(Output output, boolean enabled) {
    output.line(
        enabled
            ? "Commands are on for this project."
            : "Commands are off for this project: none of them runs. Turn them on with 'docgen"
                + " project command enable'.");
  }

  private static void requireName(String name) {
    if (!CommandService.isValidName(name)) {
      throw CliException.usage(
          "Invalid command name: '" + name + "'.",
          "Use lower-case letters, digits and '-', starting with a letter, up to 40 characters.");
    }
  }
}
