package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.doctor.Check;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.doctor.Surroundings;
import java.nio.file.Path;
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

  @Option(
      names = "--export",
      paramLabel = "<file>",
      description = {
        "Also write the report to a new file, to send to whoever helps you: Markdown (.md) or JSON"
            + " (.json).",
        "It leaves out paths, names of projects and anything they contain."
      })
  private Path export;

  /** What the exported file says about itself. */
  static final String LEFT_OUT =
      "This file was written without paths, names of projects, contents, prompts, answers of"
          + " models, memories, keys or variables of the environment. Read it before you send it to"
          + " someone; DocGen sends it nowhere.";

  private final CliContext context;

  DoctorCommand(CliContext context) {
    this.context = context;
  }

  @Override
  public Integer call() {
    ExportFile file = export == null ? null : ExportFile.of(context, export);
    EnvironmentDoctor.Examination found =
        new EnvironmentDoctor(context, SystemCheck::startEngine, Surroundings.current()).examine();
    EnvironmentReport report = found.report();
    if (context.output().json()) {
      context.output().json(report);
    } else {
      new EnvironmentText(context.output()).print(report, verbose);
    }
    if (file != null) {
      Path written = file.write(found.shareable(), () -> EnvironmentMarkdown.of(found.shareable()));
      context.output().notice("Written to " + written + ", without paths or names of projects.");
      context.output().notice("Read it before you send it to someone; DocGen sends it nowhere.");
    }
    return exitCode(report);
  }

  static int exitCode(EnvironmentReport report) {
    return report.overall() == Check.State.ERROR ? ExitCodes.UNAVAILABLE : ExitCodes.OK;
  }
}
