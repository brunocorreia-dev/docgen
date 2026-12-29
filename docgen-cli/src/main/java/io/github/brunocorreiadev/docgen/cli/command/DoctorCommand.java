package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.doctor.Check;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.doctor.Surroundings;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code docgen doctor}: everything DocGen depends on, what works, and what to do about the rest.
 *
 * <p>{@code docgen status} answers "can DocGen work right now?" and fails when the Core does not
 * start. This answers "what is wrong here?", so it reports that failure like any other finding and
 * goes on with what can still be checked.
 *
 * <p>The exit codes are the ones of {@code docgen status}: 0 when DocGen works, perhaps without a
 * part of it, and 5 when it cannot work.
 */
@Command(
    name = "doctor",
    description = {
      "Check the installation, the data, the engine, Ollama and this machine, and say what to do.",
      "Sets nothing up, downloads nothing and runs no model. Works before 'docgen init' too."
    })
public final class DoctorCommand implements Callable<Integer> {

  @Option(
      names = {"-v", "--verbose"},
      description = "Show the versions, the installed models and every action, not only the next.")
  private boolean verbose;

  private final CliContext context;

  DoctorCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    EnvironmentReport report =
        new EnvironmentDoctor(context, SystemCheck::startEngine, Surroundings.current()).examine();
    if (context.output().json()) {
      context.output().json(report);
    } else {
      new EnvironmentText(context.output()).print(report, verbose);
    }
    return exitCode(report);
  }

  static int exitCode(EnvironmentReport report) {
    return report.overall() == Check.State.ERROR ? ExitCodes.UNAVAILABLE : ExitCodes.OK;
  }
}
