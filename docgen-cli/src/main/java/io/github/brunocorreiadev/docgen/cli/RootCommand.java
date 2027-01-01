package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.cli.command.AgentCommand;
import io.github.brunocorreiadev.docgen.cli.command.AnalyzeCommand;
import io.github.brunocorreiadev.docgen.cli.command.ArchitectureCommand;
import io.github.brunocorreiadev.docgen.cli.command.BackupCommand;
import io.github.brunocorreiadev.docgen.cli.command.DebugCommand;
import io.github.brunocorreiadev.docgen.cli.command.DoctorCommand;
import io.github.brunocorreiadev.docgen.cli.command.ExecuteCommand;
import io.github.brunocorreiadev.docgen.cli.command.InitCommand;
import io.github.brunocorreiadev.docgen.cli.command.MemoryCommand;
import io.github.brunocorreiadev.docgen.cli.command.OperationCommand;
import io.github.brunocorreiadev.docgen.cli.command.PlanCommand;
import io.github.brunocorreiadev.docgen.cli.command.ProjectCommand;
import io.github.brunocorreiadev.docgen.cli.command.ReviewCommand;
import io.github.brunocorreiadev.docgen.cli.command.ServeCommand;
import io.github.brunocorreiadev.docgen.cli.command.StatusCommand;
import io.github.brunocorreiadev.docgen.cli.command.TaskCommand;
import io.github.brunocorreiadev.docgen.cli.command.WorkspaceCommand;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.HelpCommand;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.ScopeType;
import picocli.CommandLine.Spec;

/**
 * {@code docgen}: the root of the command tree.
 *
 * <p>Only implemented commands are listed in {@code subcommands}: a command is declared available
 * only once it works (B2 rule), so the help never advertises a stub.
 *
 * <p>{@code scope = INHERIT} copies {@code --help}, {@code --version} and the exit code footer to
 * every subcommand, so {@code docgen project add --help} works without repeating them.
 */
@Command(
    name = "docgen",
    mixinStandardHelpOptions = true,
    versionProvider = VersionProvider.class,
    description = {
      "Local-first software engineering assistant.",
      "New here? Run 'docgen init --guided', then 'docgen project add <path>'. 'docgen workspace'"
          + " shows what waits for you, and 'docgen doctor' what is wrong."
    },
    synopsisSubcommandLabel = "COMMAND",
    scope = ScopeType.INHERIT,
    subcommands = {
      InitCommand.class,
      ProjectCommand.class,
      AnalyzeCommand.class,
      ArchitectureCommand.class,
      TaskCommand.class,
      PlanCommand.class,
      ExecuteCommand.class,
      OperationCommand.class,
      ReviewCommand.class,
      DebugCommand.class,
      AgentCommand.class,
      MemoryCommand.class,
      BackupCommand.class,
      WorkspaceCommand.class,
      StatusCommand.class,
      DoctorCommand.class,
      ServeCommand.class,
      HelpCommand.class
    },
    footerHeading = "%nExit codes:%n",
    footer = {
      "  0    success",
      "  1    unexpected error (details in the log file)",
      "  2    invalid arguments",
      "  3    not found (project, task, note)",
      "  4    invalid state or conflict (for example, DocGen already open)",
      "  5    dependency unavailable (engine, Ollama, vault)",
      "  6    confirmation needed in non-interactive mode, or refused",
      "  130  interrupted (Ctrl+C)",
      "",
      "Documentation: docs/cli/README.md"
    })
final class RootCommand implements Callable<Integer> {

  @Mixin GlobalOptions options;

  @Spec CommandSpec spec;

  /** {@code docgen} alone shows the usage on standard error and counts as a usage error. */
  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }
}
